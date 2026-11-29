# B3 Log and Search Plane TLS Spike Report

> Language: [English](./log-search-tls-spike-report.md) · [中文](../../zh/spike/log-search-tls-spike-report.md)

Date: 2026-11-21

Scope: Elasticsearch 9.5.5, Kafka 4.4.0, Logstash 9.5.5, Kibana 9.5.5, Grafana 13.2.6,
elasticsearch-exporter v1.11.0, RocketMQ 5.5.0 Proxy.

## 1. Elasticsearch 9.5.5

### Configuration

```yaml
xpack.security.enabled: true
xpack.security.http.ssl.enabled: true
xpack.security.http.ssl.certificate: /usr/share/elasticsearch/config/certs/portal.pem
xpack.security.http.ssl.key: /usr/share/elasticsearch/config/certs/portal-key.pem
xpack.security.transport.ssl.enabled: true
xpack.security.transport.ssl.verification_mode: certificate
xpack.security.transport.ssl.certificate: /usr/share/elasticsearch/config/certs/portal.pem
xpack.security.transport.ssl.key: /usr/share/elasticsearch/config/certs/portal-key.pem
xpack.security.transport.ssl.certificate_authorities: /usr/share/elasticsearch/config/certs/rootCA.pem
```

### Key Findings

1. **Certificates must be inside the ES configuration directory**. ES 9.5's entitlement policy refuses to read `/certs/portal.pem`:

   ```text
   cannot read configured PEM certificate_authorities [/certs/portal.pem]
   because access to read the file is blocked; SSL resources should be placed in
   the [/usr/share/elasticsearch/config] directory
   ```

   Therefore compose must mount certificates at `/usr/share/elasticsearch/config/certs`; the `/certs` path used by other components cannot be reused.
2. **A volume without security can enable security directly**. First start with `xpack.security.enabled: false` and write data; stop, then restart with the security configuration + `ELASTIC_PASSWORD`. ES creates `.security-7` automatically, and HTTPS + credentials return 200; no manual `elasticsearch-reset-password` is needed. If an old volume is already in a bad state, resetting the password or rebuilding the local volume remains the fallback.
3. Verification matrix:
   - `https://localhost:19200` + CA + correct credentials: 200
   - `http://localhost:19200`: empty response, no data
   - HTTPS without CA: certificate verification fails
   - HTTPS + wrong password: 401

## 2. Kafka 4.4.0

### Configuration

All three listeners use SSL:

```text
SSL://:9092, SSL_HOST://:19092, CONTROLLER://:9093
KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=SSL:SSL,SSL_HOST:SSL,CONTROLLER:SSL
KAFKA_INTER_BROKER_LISTENER_NAME=SSL
KAFKA_CONTROLLER_QUORUM_VOTERS=1@localhost:9093
```

### Key Findings

1. **The image's SSL configuration entry is not `KAFKA_SSL_KEYSTORE_LOCATION`**. `/etc/kafka/docker/configure` requires:
   - `KAFKA_SSL_KEYSTORE_FILENAME`
   - `KAFKA_SSL_KEY_CREDENTIALS`
   - `KAFKA_SSL_KEYSTORE_CREDENTIALS`
   - Files live in `/etc/kafka/secrets/`, and the credential file contains the password in plaintext.
2. **When client auth is none, the image does not set a truststore automatically**. Controller/broker outbound SSL still needs a truststore, otherwise startup fails with:

   ```text
   PKIX path building failed: unable to find valid certification path
   ```

   `KAFKA_SSL_TRUSTSTORE_LOCATION`, `KAFKA_SSL_TRUSTSTORE_PASSWORD` and `KAFKA_SSL_TRUSTSTORE_TYPE` must be passed explicitly.
3. Kafka 4.4 console producer/consumer use `--command-config`; `--producer-config` / `--consumer-config` are not recognized.
4. Verification results:
   - SSL topic creation, production and consumption succeed
   - Host port 19092 completes a TLS 1.3 handshake with `Verify return code: 0`
   - A PLAINTEXT producer cannot establish metadata and times out
   - An SSL producer without a truststore fails with PKIX

## 3. Logstash 9.5.5

Available configuration keys:

```ruby
input {
  kafka {
    bootstrap_servers => "localhost:19092"
    security_protocol => "SSL"
    ssl_truststore_location => "/certs/truststore.p12"
    ssl_truststore_password => "changeit"
    ssl_truststore_type => "PKCS12"
    ssl_endpoint_identification_algorithm => "https"
  }
}
output {
  elasticsearch {
    hosts => ["https://localhost:19200"]
    ssl_enabled => true
    ssl_certificate_authorities => "/certs/rootCA.pem"
    user => "elastic"
    password => "<env>"
  }
}
```

Result: the probe is written from Kafka, passes through Logstash into ES, and a query by traceId matches
1 row. When mounting a pipeline, Logstash should override the default `logstash.conf`; otherwise the
default beats input conflicts with host port 5044 on the host.

## 4. Kibana 9.5.5

1. **The `elastic` superuser cannot be used to connect**. Kibana fails directly at startup:

   ```text
   value of "elastic" is forbidden. This is a superuser account that cannot
   write to system indices that Kibana needs to function.
   ```

2. The `kibana_system` user works:

   ```bash
   curl --cacert rootCA.pem -u elastic:$ELASTIC_PASSWORD -X POST \
     -H 'Content-Type: application/json' \
     -d '{"password":"..."}' \
     https://localhost:9200/_security/user/kibana_system/_password
   ```

   Kibana environment variables:

   ```text
   ELASTICSEARCH_HOSTS=https://elasticsearch:9200
   ELASTICSEARCH_USERNAME=kibana_system
   ELASTICSEARCH_PASSWORD=<kibana_system password>
   ELASTICSEARCH_SSL_CERTIFICATEAUTHORITIES=/certs/rootCA.pem
   ```

3. After startup, `/api/status` returns 200 and the ES connection has no certificate errors.

## 5. Grafana 13.2.6

Data source provisioning works:

```yaml
url: https://elasticsearch:9200
basicAuth: true
basicAuthUser: elastic
secureJsonData:
  basicAuthPassword: <env>
  tlsCACert: $__file{/certs/rootCA.pem}
jsonData:
  tlsAuthWithCACert: true
  index: iboot-logs-*
```

`$__file{}` works in this version, and the data source health check returns:

```json
{"message":"Elasticsearch data source is healthy.","status":"OK"}
```

## 6. elasticsearch-exporter v1.11.0

Available parameters:

```text
--es.uri=https://elastic:<password>@elasticsearch:9200
--es.ca=/certs/rootCA.pem
```

`/metrics` returns 200 and includes `elasticsearch_cluster_health_status` and `elasticsearch_indices_docs`.
Credentials appear in process arguments and are for local development only; production should use a
dedicated secret injection method.

## 7. RocketMQ 5.5.0 Proxy

Configuration:

```json
{
  "rocketMQClusterName": "DefaultCluster",
  "useEndpointPortFromRequest": true,
  "tlsTestModeEnable": false,
  "tlsKeyPath": "/certs/portal-key.pem",
  "tlsCertPath": "/certs/portal.pem"
}
```

Result: the proxy starts; `openssl s_client` against 8081 returns `TLSv1.3` with `Verify return code: 0`.

Boundaries (carried from B0 and re-checked in this round):

- The Proxy uses protocol detection; the same port still accepts plaintext, and TLS is not enforced.
- RocketMQ client 5.2.2's SSL branch uses `InsecureTrustManagerFactory` and does not verify the CA or hostname.
- Therefore it can only be registered as an "encrypted channel", not as zero-trust identity or mTLS capability.

## 8. Direct Impact on Implementation

- The ES compose certificate mount point changes to `/usr/share/elasticsearch/config/certs`.
- Kafka compose uses `/etc/kafka/secrets` + filename/credentials variables and passes an additional truststore.
- Kibana uses `kibana_system`, whose password must be set idempotently; `elastic` cannot be reused.
- `tls-init.sh` must generate `kafka-keystore.p12` and key/keystore password files.
- Logstash's pipeline overrides the default configuration, avoiding the default 5044 input.
- Grafana uses `$__file{}`; the exporter embeds credentials in the URI.

## 9. Reproduction Commands

The commands below run after `docker/certs` has been generated and `docker/certs/runtime` exists:

```bash
# ES
docker run -d --name b3-es -p 19200:9200 \
  -e ELASTIC_PASSWORD=iboot-dev-elastic \
  -v $PWD/.cache/iboot-b3-spike/elasticsearch.yml:/usr/share/elasticsearch/config/elasticsearch.yml:ro \
  -v $PWD/docker/certs/runtime:/usr/share/elasticsearch/config/certs:ro \
  -v b3_es_data:/usr/share/elasticsearch/data elasticsearch:9.5.5

curl --cacert docker/certs/ca/rootCA.pem -u elastic:iboot-dev-elastic \
  https://localhost:19200/_cluster/health

# Kafka client configuration
security.protocol=SSL
ssl.truststore.location=/etc/kafka/secrets/truststore.p12
ssl.truststore.password=changeit
ssl.truststore.type=PKCS12
ssl.endpoint.identification.algorithm=HTTPS

# Logstash
docker run --rm --network host \
  -v $PWD/.cache/iboot-b3-spike/logstash/pipeline.conf:/usr/share/logstash/pipeline/logstash.conf:ro \
  -v $PWD/docker/certs/runtime:/certs:ro logstash:9.5.5

# Grafana data source health check
docker exec b3-grafana curl -u admin:admin \
  http://localhost:13000/api/datasources/uid/b3-es-tls/health
```

The spike containers (`b3-es`, `b3-kafka`, `b3-logstash`, `b3-kibana`, `b3-grafana`, `b3-es-exporter`,
`b3-rmq-proxy`) were deleted after the report and are not under version control.
