# 27 TLS and Zero Trust Guide

> Language: [English](./27-tls-zero-trust-guide.md) · [中文](../zh/27-TLS 与零信任操作指南.md)

> Applies to: iBoot 1.0.0 release. This document is the single operational authority for local TLS:
> certificate generation, public origins, client trust, acceptance, troubleshooting and rollback. B0
> measured conclusions are in [TLS and Zero Trust Spike Report](./spike/tls-zero-trust-spike-report.md).

## 1. Scope and Boundaries

Encryption scope completed so far:

- Browser/CLI → portal (L1 edge TLS); portal → gateway; service-to-service calls and JWKS.
- Core data plane such as MySQL, Redis, Silo and Neo4j; the Elasticsearch/Kafka/Logstash log and search plane; Tempo's OTLP reporting and query plane; Kafka SASL and Redis named ACLs; the Grafana/Prometheus/Alertmanager/Thanos/Kibana consoles.
- Nacos HTTP/console HTTPS and gRPC mTLS; the RocketMQ application entry accepts TLS only and enables ACL, with clients verifying the server certificate and hostname through a compatibility layer (see §19/§22/§26).
- Seata has no native TLS/authentication and is an explicit exception on the `tx` network, accessible only to workflow/system (see §19).
- The ten deployable services' HTTPS ports require client certificates; the gateway, service-to-service calls, the portal and Prometheus/blackbox each present a workload certificate (B5.2, see §18).
- In full Docker deployment, the portal is the only public entry; on the host only 80/443 listen across interfaces, and other published container ports bind loopback only (§12). In host development mode, Java processes also listen on loopback only (B5.10).
- Servers use the client certificate's SPIFFE URI SAN (CN fallback) for path-level service-to-service authorization (B5.4/B5.8); B5.14 introduces OPA centralized decisions and a SPIRE Workload API demo; no Kubernetes mesh is deployed, and method-level business permissions remain with JWT.

## 2. Certificates

### 2.1 Generation

```bash
scripts/tls-init.sh             # Generate/re-sign when missing or remaining validity < 30 days
scripts/tls-init.sh --force     # Force re-sign
scripts/tls-init.sh --check     # Only check validity and certificate purposes
scripts/tls-init.sh --sync-only # Only rebuild the trust store and runtime copies
```

Certificates are written to `docker/certs/` (ignored by `.gitignore`):

| File | Purpose |
|---|---|
| `ca/rootCA.pem` | Local CA for nginx / Node / curl |
| `ca/rootCA-key.pem` | CA private key, mode 0600, never committed |
| `portal.pem` / `portal-key.pem` | Shared leaf certificate for the portal, Nacos, Tempo and observability consoles; the portal also uses it as the client certificate for upstream access |
| `services/<service>.pem` / `<service>-key.pem` | Each deployable service's own leaf certificate and key, used for both server and client identity |
| `clients/prometheus.pem` / `clients/blackbox.pem` and similar | Probe client certificates for Prometheus and blackbox |
| `truststore.p12` | Java trust store with the local CA plus JDK public roots, password `changeit` |

The shared portal certificate's SANs cover `localhost`, `127.0.0.1`, `::1`, `host.docker.internal`,
`*.iboot.local` and all service names; each service certificate's SANs cover its own service name,
`localhost`, `127.0.0.1`, `::1` and `host.docker.internal`. Service and portal leaf certificate EKUs
include both `serverAuth` and `clientAuth`; probe client certificates include only `clientAuth`. Since
B5.2, `--check` rejects old certificates missing `clientAuth` and re-signs automatically.

The first generation creates the local CA with `mkcert`; afterwards leaf certificates are signed by
`openssl` with the same CA; the browser trust chain stays unchanged. The script depends on `mkcert`,
`openssl` and `keytool`. When mkcert is missing:

```bash
# Ubuntu
sudo apt-get install -y mkcert libnss3-tools
# Or build from source
go install filippo.io/mkcert@v1.4.4
export PATH="$(go env GOPATH)/bin:$PATH"
```

`truststore.p12` merges the JDK's own `cacerts` (public roots) with the local CA: internal mTLS is
still validated by the local CA, while public endpoints such as model services are validated by
public roots. It never uses trust-all or disables hostname verification. The script locates `cacerts`
in this order: `IBOOT_TRUSTSTORE_CACERTS`, `$JAVA_HOME/lib/security/cacerts`, then the path derived
from the `java` executable. If none exists it fails and asks for an explicit path instead of
generating a local-CA-only trust store. After a JDK upgrade, rerun `scripts/tls-init.sh --sync-only`
and restart the processes that use this trust store. To verify:

```bash
keytool -list -keystore docker/certs/truststore.p12 -storepass changeit \
  | grep -E 'iboot-local-ca-|trustedCertEntry' | wc -l
```

### 2.2 Browser Trust

`mkcert -install` writes the system/browser trust store and may require administrator privileges; the
script does not run it for you:

```bash
CAROOT=docker/certs/ca mkcert -install
```

Restart the browser afterwards. Without this step the browser warns; the CLI and curl are unaffected
because they use the CA under `docker/certs/`.

### 2.3 Rotation and Expiry

- When a leaf certificate's remaining validity is under 30 days or it lacks the `clientAuth` purpose, `tls-init.sh` re-signs it and `scripts/regress/tls.sh` fails with a hint.
- After re-signing, restart the portal (Vite/nginx) and containers using the certificates; the browser does not need to reinstall the CA.
- The CA private key stays on this machine only; deleting `docker/certs/ca/` invalidates all leaf certificates and requires regeneration and re-trust.

## 3. Public Origins

The OAuth2 issuer must equal the authorization-server origin the browser actually accesses. Each runtime
mode has one public origin:

| Mode | Public origin | Portal | Auth issuer | CLI context |
|---|---|---|---|---|
| Host development | `https://localhost:5173` | Vite | `https://localhost:5173` | `dev` (default) |
| Full Docker | `https://localhost` | Portal nginx 443 | `https://localhost` | `docker` |

The portal reverse-proxies these paths to the gateway: `/oauth2/**`, `/.well-known/**`, `/login`,
`/connect/**`, `/api/**` (CLI) and the existing `/iboot/api`, `/iboot/ai`. OIDC paths must preserve the
original Host; Vite's OIDC proxy uses `changeOrigin: false` and forwards `X-Forwarded-Proto: https`.

## 4. Configuration

### 4.1 Host Development

`scripts/dev-init.sh` does the following automatically:

- Calls `scripts/tls-init.sh`;
- Exports `IBOOT_PUBLIC_ORIGIN=https://localhost:5173`;
- Derives `IBOOT_AUTH_ISSUER`, `IBOOT_AUTH_REDIRECT_URI`, `IBOOT_AUTH_LOGOUT_REDIRECT_URI`;
- Exports `NODE_EXTRA_CA_CERTS=docker/certs/ca/rootCA.pem`;
- Starts the portal dev server and waits for `https://localhost:5173` to be ready.

```bash
scripts/dev-init.sh --frontend
# Portal: https://localhost:5173
```

### 4.2 Full Docker Deployment

```bash
scripts/docker-deploy.sh up
# Portal: https://localhost
```

`docker-deploy.sh` calls `tls-init.sh` before build/startup; missing certificates fail before containers
start. Compose mounts `docker/certs/` read-only into the portal container, and the portal health check
verifies 443 with the local CA. The portal build argument `IBOOT_PORTAL_OIDC_ISSUER` defaults to
`https://localhost` and does not reuse the host-development `VITE_OIDC_ISSUER`.

### 4.3 CLI

```bash
export IBOOT_CLI_TRUSTSTORE="$PWD/docker/certs/truststore.p12"
./bin/iboot login
```

The host-development default context `dev` points at `https://localhost:5173` and requires Vite to be
running. Docker deployment adds a separate context:

```bash
./bin/iboot config add docker \
  --base-url https://localhost --issuer https://localhost --use
```

`bin/iboot` reads `IBOOT_CLI_TRUSTSTORE` / `IBOOT_CLI_TRUSTSTORE_PASSWORD` and injects
`javax.net.ssl.trustStore`. Non-loopback `http://` base URLs are rejected.

### 4.4 Regression

Host regression requires the portal dev server to be running (`scripts/dev-init.sh --frontend`); full
Docker deployment requires the portal container to be healthy.

```bash
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/regress.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/tls.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" \
IBOOT_CLI_TRUSTSTORE="$PWD/docker/certs/truststore.p12" scripts/regress/cli.sh
```

Full Docker deployment overrides to `https://localhost` and `https://localhost/callback`. Regression
scripts forbid bypassing certificate verification with `-k`.

## 5. Acceptance

1. `curl --cacert docker/certs/ca/rootCA.pem https://localhost:5173/` (or Docker's `https://localhost/`) returns 200; without the CA it must fail.
2. The browser completes login, logout, SSE push and file upload/download with no certificate warnings.
3. The OIDC discovery document issuer matches the public origin: `curl --cacert ... https://localhost:5173/.well-known/openid-configuration`.
4. `scripts/regress/tls.sh` all passes; `regress.sh` and `cli.sh` pass.
5. Certificate remaining validity is at least 30 days.

## 6. Troubleshooting

| Symptom | Handling |
|---|---|
| Browser certificate warning | Run `CAROOT=docker/certs/ca mkcert -install` and restart the browser |
| `curl` certificate verification failure | Add `--cacert docker/certs/ca/rootCA.pem`; do not use `-k` |
| CLI certificate error | Set `IBOOT_CLI_TRUSTSTORE="$PWD/docker/certs/truststore.p12"` |
| Vite startup fails with `ENOENT portal.pem` | Run `scripts/tls-init.sh`; confirm `IBOOT_TLS_CERT_DIR` |
| Wrong callback address after login | Confirm issuer, `VITE_OIDC_ISSUER` and `IBOOT_AUTH_REDIRECT_URI` point at the same public origin |
| Login page 404 or redirects to portal home | Confirm the portal/Vite proxies `/login`, `/oauth2/**`, `/.well-known/**` |
| Cookie lacks `Secure` | Confirm the auth service has `IBOOT_AUTH_COOKIE_SECURE=true` and the proxy forwards `X-Forwarded-Proto: https` |
| Docker portal unhealthy | Confirm the three files under `docker/certs/` are mounted; check `docker compose logs iboot-portal` |
| `https://localhost` will not open | Confirm compose publishes `443:443`; check portal health with `docker compose ps` |
| 301 loop | Confirm 80 only returns 301 and the 443 server no longer redirects |
| Service-to-service call returns 500 or "数据权限范围不可用，已拒绝查询" | Confirm Nacos instances register `secure=true` and instance addresses match certificate SANs (host 127.0.0.1 / Docker service names) |
| JDBC certificate or hostname error | Confirm `MYSQL_SSL_PARAMS=sslMode=VERIFY_IDENTITY...` and the JVM truststore; do not revert to `useSSL=false` |
| Redis connection closed | Confirm the server exposes only TLS ports and the client has `REDIS_SSL_ENABLED=true` |
| Silo connection failure | Confirm the endpoint is `https://`, Silo uses `--certs-dir`, and the client JVM truststore is valid |
| Gateway upstream 502 | Confirm the gateway route uses HTTPS and the truststore is effective; `lb://` instances register `secure=true` |
| Neo4j connection failure | Confirm the URI is `bolt+s://`, the driver uses the JVM truststore, and the Bolt TLS policy is enabled |

## 7. Plaintext Fallback and Rollback

- **Host development**: `IBOOT_TLS_ENABLED=false scripts/dev-init.sh --frontend` starts Vite over HTTP and logs a plaintext-mode warning. This mode is for troubleshooting only; regression and acceptance must not pass in it.
- **Docker**: B1 provides no plaintext fallback; roll back with the previous image and compose, or `git revert` this change. Do not "work around" problems by disabling nginx certificate verification or changing 443 back to 80.
- After rollback, the old `http://localhost:8088` client entry becomes available again, but the auth issuer, portal callback, CLI context and regression addresses must be restored together; do not mix tokens between old and new origins.

## 8. Internal TLS (B2)

B2 switches portal-to-gateway, service-to-service, JWKS and the core data plane to TLS without changing
the public entry.

### 8.1 Server Side

- The gateway keeps `8088` but provides HTTPS only; portal nginx and Vite upstreams change to `https://`.
- The eight business services, the gateway and the operations console all enable `server.ssl.bundle=iboot`:
  - `iboot-kernel` provides the file, and the eight business services import it with `spring.config.import`;
  - The gateway and operations console do not depend on the kernel and each place the same file under `src/main/resources`.
- The ten deployable services load their own `services/<service>.pem` / `<service>-key.pem` through `IBOOT_TLS_CERT_FILE` / `IBOOT_TLS_KEY_FILE`; SANs include the service name, `localhost` and `127.0.0.1`.
- Since B5.2, `iboot-tls.yml` also sets `server.ssl.client-auth=need`: service ports accept only client certificates signed by the local CA; TLS connections without a certificate fail during the handshake.
- The portal, Nacos, Tempo and observability consoles keep using the shared `portal.pem` / `portal-key.pem`; both are signed by the same local CA, so the trust chain is unchanged. The portal uses it as the client certificate for upstream access.

### 8.2 Trust Chain

- Spring clients use the SSL bundle (`spring.http.clients.ssl.bundle=iboot`) and automatically present their own service certificate as the client certificate; the gateway additionally sets `spring.cloud.gateway.server.webflux.httpclient.ssl.ssl-bundle=iboot`.
- Portal nginx presents the portal certificate with `proxy_ssl_certificate`; the host Vite proxy sets `ca` / `cert` / `key`. Prometheus and blackbox use `clients/prometheus.pem` and `clients/blackbox.pem` respectively.
- Non-Spring clients such as Druid, the MinIO SDK and the Neo4j driver use the JVM trust store: `-Djavax.net.ssl.trustStore=docker/certs/truststore.p12`.
- That trust store contains both the local CA and the JDK public roots: internal components are still validated only by the local CA, while public endpoints are validated by public roots. Restart the process after rebuilding the trust store.
- On the host, `dev-init.sh` injects it into every Java process; in Docker, compose injects it through `JAVA_TOOL_OPTIONS`.
- Nacos registration instances use `secure=true`, and the gateway's `lb://` chooses HTTPS accordingly. Host services register with `127.0.0.1` (covered by certificate SANs), and Docker services register by service name (resolved by Docker DNS).

### 8.3 Core Data Plane

| Component | Server side | Client side |
|---|---|---|
| MySQL | `--ssl-ca/--ssl-cert/--ssl-key` + `require_secure_transport=ON` | `sslMode=VERIFY_IDENTITY&requireSSL=true`, Druid + JVM trust store |
| Redis | Listens on TLS ports only | `spring.data.redis.ssl.enabled=true`, Lettuce + JVM trust store |
| Silo | `--certs-dir /certs` | Internal/public endpoints use `https://`, MinIO SDK + JVM trust store |
| Neo4j (graph) | Bolt TLS policy | `bolt+s://`, driver + JVM trust store |

### 8.4 Acceptance

```bash
scripts/regress/truststore.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/tls.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/internal-tls.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/regress.sh
```

`internal-tls.sh` covers per-port TLS, rejection without a client certificate, each service certificate's
`serverAuth`/`clientAuth` purposes, unique certificate fingerprints, the portal certificate usable as a
client, gateway→service, JWKS, MySQL ciphers, Redis/Silo plaintext rejection and Neo4j (when the graph
profile runs).

### 8.5 Boundaries and Fallback

- Nacos TLS is completed separately in B4, see section 10; B2 itself does not claim full zero trust.
- **No runtime internal plaintext fallback is provided**: `IBOOT_INTERNAL_TLS_ENABLED=false` makes `dev-init.sh` fail before startup. Half-open internal TLS would break service-to-service, JWKS and the data plane at once, costing more to diagnose than a direct rollback.
- Roll back with the previous commit/image and compose, or `git revert`. B1's edge rollback `IBOOT_TLS_ENABLED=false` still affects only the public entry and does not change internal TLS.
- To roll back only B5.2 mutual authentication, remove `server.ssl.client-auth` and rebuild the services; certificates may be kept and one-way TLS clients become usable again.

### 8.6 Token Exchange and Audience (S1)

mTLS proves *which service* is calling; token exchange narrows *whom it represents* and *which audience it may reach*. When a service calls downstream on behalf of a user, it uses its own client credentials to obtain a derived token with narrowed `aud` / `scope`, and downstream no longer receives the user's raw JWT. A derived token with a mismatched audience is rejected by the resource service; the derived token reuses the source session `jti`, so logout, forced offline and PAT revocation take effect immediately. See [docs/en/23 §8.9](23-microservice-foundation-guide.md#89-service-to-service-token-exchange-s1) for operation and configuration details.

## 9. Log and Search Plane TLS (B3)

B3 switches the centralized log and search plane to TLS on top of B2 and codifies RocketMQ's boundary as
"encrypted channel only".

### 9.1 Elasticsearch

- ES 9.5 enables `xpack.security.enabled=true`, with TLS on both HTTP and transport.
- Certificates must be inside the ES configuration directory (a 9.5 entitlement restriction): `/usr/share/elasticsearch/config/certs/`; the `/certs` mount used by other components cannot be reused.
- Credentials are injected from `.env` `ELASTIC_PASSWORD`; Kibana uses `kibana_system`, whose password is idempotently synced by the one-off `elasticsearch-init`; the `elastic` superuser must not be used.
- Spring clients use `spring.elasticsearch.restclient.ssl.bundle=iboot` from the shared `iboot-tls.yml`, and the address must be `https://`.
- Logstash, Kibana, Grafana and elasticsearch-exporter all verify with the local CA; Grafana injects the CA with `$__file{/certs/rootCA.pem}`.

Verification:

```bash
curl --cacert docker/certs/ca/rootCA.pem -u elastic:"$ELASTIC_PASSWORD" \
  https://localhost:9200/_cluster/health
curl -s -o /dev/null -w '%{http_code}\n' http://localhost:9200/_cluster/health   # should be 000
```

### 9.2 Kafka

- All three listeners use SASL_SSL: `INTERNAL://kafka:9092`, `HOST://localhost:29092`, `CONTROLLER://:9093`; the controller is not published to the host, and nodes use the `broker` account.
- `tls-init.sh` additionally generates `runtime/kafka-keystore.p12` and a password file.
- The image's configure script requires `KAFKA_SSL_KEYSTORE_FILENAME`, `KAFKA_SSL_KEY_CREDENTIALS`, `KAFKA_SSL_KEYSTORE_CREDENTIALS`, with files in `/etc/kafka/secrets`.
- When client auth is `none`, the image does not inject the truststore automatically; controller egress still needs an explicit `KAFKA_SSL_TRUSTSTORE_LOCATION`, otherwise startup fails with PKIX. After listener names changed to `INTERNAL`/`HOST` without underscores, the image no longer injects the keystore automatically, so `KAFKA_SSL_KEYSTORE_LOCATION` and the password must be set explicitly.
- SASL/PLAIN accounts are separated by purpose: `iboot_log` (write logs), `iboot_logstash` (read logs and consumer group), `iboot_tools` (initialization/operations superuser), `broker` (inter-node). `StandardAuthorizer` denies by default when no ACL matches.
- `KafkaAppender` defaults to `security.protocol=SASL_SSL`; the host truststore is `docker/certs/truststore.p12`, `/certs/truststore.p12` in containers.

Verification:

```bash
scripts/regress/log-search-tls.sh
scripts/regress/log-pipeline.sh --drills
```

### 9.3 Logstash and the Log Pipeline

- The Kafka input uses `security_protocol=SASL_SSL`, the `iboot_logstash` account and a PKCS12 truststore; the ES output uses `https://`, `ssl_certificate_authorities` and credentials.
- The end-to-end probe must travel from Kafka through Logstash into ES and be searchable by `traceId`.
- Business traffic keeps working when Kafka or Logstash is unavailable; logs resume automatically after recovery.

### 9.4 RocketMQ TLS-only Entry

- The application entry is `rocketmq-tls` (nginx stream + `ssl_preread`): it forwards TLS ClientHello only and closes non-TLS connections; TLS still completes end to end between client and Proxy.
- workflow and notify connect to `rocketmq-tls:8081` with `IBOOT_ROCKETMQ_SSL_ENABLED=true`; host development uses `localhost:18081`. The Proxy's native 8080/8081 are no longer published to the host.
- Clients use `enableSsl=true` and verify the server certificate chain and the `rocketmq-tls` hostname through the B5.12 compatibility layer; the upstream 5.2.2 hard-coded limitation is patched by that layer (see §26).
- B5.6 added ACL and caller accounts. The path is still not mTLS: clients have no certificate identity, and caller identity comes from ACL credentials; documentation and regression output must not describe ACL as mTLS.

### 9.5 Acceptance and Rollback

```bash
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/log-search-tls.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/log-pipeline.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/log-pipeline.sh --drills
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/regress.sh
```

Roll back with the previous commit/image and compose, restoring the old ES/Kafka configuration. An
existing ES volume can enable security directly with `ELASTIC_PASSWORD`; if the old volume is in a bad
state, run `docker exec iboot-elasticsearch bin/elasticsearch-reset-password -u elastic` or rebuild the
local volume. Returning Kafka to PLAINTEXT requires rebuilding the broker container; there is no runtime
automatic plaintext fallback switch.

## 10. Nacos TLS (B4)

Nacos 3.3's HTTP API, console and gRPC channel have switched to TLS; gRPC further requires client
certificates (mTLS).

- `tls-init.sh` generates `runtime/nacos-keystore.p12`, mounted by compose at `/certs`.
- HTTP/console enable HTTPS through Spring Boot `server.ssl`; gRPC enables TLS through JVM system properties such as `nacos.remote.server.rpc.tls.enableTls=true`. Plain environment variables cannot map camelCase, so `JAVA_TOOL_OPTIONS` or `application.properties` must be used.
- Clients inject before JVM startup: `-Dnacos.remote.client.rpc.tls.enable=true`, `-Dnacos.remote.client.rpc.tls.trustCollectionChainPath=file:<cert-dir>/ca/rootCA.pem`, `-Dnacos.remote.client.rpc.tls.trustAll=false`, `-Dnacos.remote.client.rpc.tls.mutualAuth=true`, `-Dnacos.remote.client.rpc.tls.certChainFile=file:<cert-dir>/services/iboot-<service>.pem`, `-Dnacos.remote.client.rpc.tls.certPrivateKey=file:<cert-dir>/services/iboot-<service>-key.pem`; `serverAddr` remains `host:8848`.
- The gRPC port offset is unchanged: 8848 → 9848; 9849 is the internal cluster port and is not mapped to the host.
- `sentinel-init.sh`, `dev-init.sh` health checks and Docker console URLs all use HTTPS + local CA; the portal removed the `/nacos-console` proxy, and the Nacos console opens `/next/` directly in a new tab.
- Nacos HTTP and gRPC enable service-account authentication and authorization (B4.3); gRPC enables mTLS and each service presents its own workload certificate (Docker mounts it at `/certs/nacos-client.pem`). The certificate is used for attribution; Nacos does not authorize resources by certificate subject; local console authentication remains disabled (see §13.5).

Verification:

```bash
curl --cacert docker/certs/ca/rootCA.pem https://localhost:8848/nacos/v1/ns/operator/metrics
curl --cacert docker/certs/ca/rootCA.pem https://localhost:8849/v3/console/health/readiness
echo | openssl s_client -connect localhost:9848 -tls1_2 -CAfile docker/certs/ca/rootCA.pem \
  -cert docker/certs/portal.pem -key docker/certs/portal-key.pem
scripts/regress/internal-tls.sh
```

Rollback: restore the previous compose/image and the plaintext Nacos configuration; there is no runtime
plaintext fallback switch.

## 11. Relationship to Later Batches

- B2: portal-to-gateway, service-to-service, JWKS, MySQL/Redis/Silo/Neo4j TLS; done.
- B3: ES/Kafka/Logstash log and search plane TLS; done; RocketMQ is only an encrypted channel and cannot claim server authentication or mandatory TLS.
- B4: Nacos TLS, port convergence and network segmentation are done; middleware account authentication is done by `harden-middleware-auth` (MySQL/Redis/Silo/Nacos); defaults and operational wrap-up are done by `harden-operational-defaults` (dedicated ES accounts, Grafana/Neo4j defaults, certificate alerts, plaintext audit).
- B4.5: Tempo's OTLP reporting and query path TLS is done (`add-tempo-tls`).
- B4.6: Kafka SASL/ACL and Redis named ACL are done (`harden-kafka-redis-auth`).
- B4.7: observability query and console TLS is done (`harden-observability-ui-tls`).
- B5.1: per-service server certificates are done (`add-service-certificates`).
- B5.2: service-to-service mTLS, per-service workload identity and probe client identity are done (`enforce-service-mtls`), see §18.
- B5.3: RocketMQ TLS-only entry and Seata network isolation/exception registration are done (`harden-rocketmq-tls-and-isolate-seata`), see §19; RocketMQ ACL and server verification are done in B5.6 / B5.12 of this guide.
- B5.4: service-to-service path-level authorization is done (`enforce-service-authorization`), see §20; per-service middleware identity is done in B5.5, SPIFFE identity in B5.8; Kubernetes service mesh remains future work.

## 12. Exposure Surface and Network Segmentation

TLS protects only the channel "after connecting", not "who is allowed to connect". This section codifies
the host exposure surface and container network boundaries of the deployment; caller identity and
authorization are handled by mTLS, SPIFFE and path-level authorization in §18/§20/§24.

### 12.1 Host Ports

| Category | Ports | Binding |
|---|---|---|
| Portal | 80 / 443 | `0.0.0.0` |
| Gateway and business services | 8080–8089 | `127.0.0.1` |
| Data plane | 3306, 6379, 9000/9001, 9200, 8848/9848/8849, 8091, 29092, 18081 (RocketMQ TLS) | `127.0.0.1` |
| Governance and observability UIs | 8858, 9090, 3000, 9093, 5601, 19192, 18082, 3200 | `127.0.0.1`; all HTTPS |
| Graph database (`graph` profile) | 7474, 7687 | `127.0.0.1` |
| Logstash, Thanos, exporters, SkyWalking Banyandb/OAP admin | not published | — |

Docker port publishing bypasses common host firewalls, so "publish to `0.0.0.0` and restrict with ufw"
does not work. For temporary access from another host, use SSH port forwarding and do not modify compose.

### 12.2 Container Networks

| Network | Members | Boundary |
|---|---|---|
| `edge` | portal, gateway, system service, operations console | single portal entry |
| `app` | gateway, operations console, eight business services, Prometheus, `rocketmq-tls` | service-to-service calls, metrics scraping and RocketMQ TLS entry |
| `data` | middleware (excluding Seata and the RocketMQ cluster), business and initialization jobs, Logstash/Kibana/Grafana/Thanos/exporters | data plane |
| `mq` | RocketMQ NameServer/Broker/Proxy/init jobs, `rocketmq-tls` | RocketMQ cluster and TLS front proxy only |
| `tx` | `seata-server`, `iboot-workflow`, `iboot-system` | transaction coordination and its two participants only |
| `obs` | Prometheus, Grafana, Alertmanager, Thanos, SkyWalking, exporters | observability components |

The portal joins only `edge` and cannot resolve `mysql`, `redis`, `elasticsearch` or `nacos`. This is not a
documentation convention but a runtime boundary checked by regression scripts.

### 12.3 Acceptance

```bash
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/exposure.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/regress.sh
```

`exposure.sh` has four groups:

1. Use `docker inspect` to assert only the portal's 80/443 bind `0.0.0.0`, all other published ports bind `127.0.0.1`, and removed mappings no longer appear.
2. Connect from the host's non-loopback IPv4 to 3306, 6379, 9200, 8848, 29092 and 18081; these must fail, while loopback addresses must succeed.
3. Container matrix: the portal reaches the gateway but fails to reach MySQL/Redis/ES/Nacos; business services reach MySQL/Nacos.
4. mq/tx isolation: workflow/system can reach Seata, others cannot; applications cannot connect directly to the RocketMQ Proxy but can reach `rocketmq-tls`. When containers are not running the matrix is explicitly skipped, but port checks still run.

### 12.4 Boundaries

- Only the network exposure published by Docker orchestration is converged; each component's internal TLS configuration is unchanged.
- In host development, Java processes started by `dev-init.sh` listen on `127.0.0.1` only, no longer binding all interfaces as Spring Boot does by default. Prometheus/blackbox reach the host loopback through `host.docker.internal`: Docker Desktop has its own proxy; when native Docker cannot connect directly, `dev-init.sh` starts a TCP relay bound only to the Docker bridge gateway (8080-8089), not widening LAN exposure. The relay stops with `--stop/down/purge`.
- Sentinel's client command port 8719 is still bound according to Sentinel's own policy; it does not carry business requests and is registered as a residual boundary.
- Middleware accounts are split per service (B5.5): MySQL, Redis and Nacos are per-service, Silo is isolated by the file/backup/AI bucket accounts; the permission boundary remains shared-database DML, and table-level grants are outside this section.
- The RocketMQ entry accepts TLS only, enables ACL, and its server certificate is verified by the B5.12 compatibility layer; Seata has no native TLS/authentication and relies only on the `tx` network and loopback publishing; both are explicit exceptions.
- Observability UIs are all HTTPS; Sentinel Dashboard completed TLS and login in B5.11 in this guide.
- Workload mTLS certificate identity is in place; SPIFFE/service mesh and per-caller authorization are outside this section's claims.

## 13. Middleware Accounts and Least Privilege (B4.3 → B5.5)

B4.3 added account authentication on top of TLS and network boundaries, but with shared accounts at the
time. B5.5 split MySQL, Redis, Nacos and Silo into per-service identities; this section describes the
current matrix, and historical shared accounts remain only in archived changes.

### 13.1 Account Matrix

| Component | Account | Purpose | Permissions |
|---|---|---|---|
| MySQL | `iboot_<service>` | Eight data services (system/workflow/file/notify/job/monitor/auth/ai) | `SELECT` on shared tables + `INSERT/UPDATE/DELETE` on the service's own tables; no database-level DML, no DDL |
| MySQL | `iboot_migrator` | Flyway migrations for `db-init` | DDL/DML on the `iboot` database; no account-management privileges; not injected into business services |
| MySQL | `iboot_provisioner` | Service-account and table-grant initialization | Create/alter accounts and grant existing business privileges; cannot gain global administration; not injected into business services |
| MySQL | `root` | First bootstrap in the container loopback only | No network login; not injected into business services |
| MySQL | `iboot_exporter` | mysqld-exporter | Read-only `PROCESS`, `REPLICATION CLIENT`, `performance_schema` |
| Redis | `iboot_<service>` | Eight data services | Named ACL accounts limited by registered key/channel patterns; monitor key-space browsing is an exception |
| Redis | `iboot_exporter` | redis-exporter and health checks | Read-only monitoring command set |
| Nacos | `iboot_<service>` | Ten services (including gateway/ops) | Independent roles; `public:*:*` service discovery + `iboot-<service>:*:*` configuration read/write |
| Nacos | `iboot` | Management scripts | `iboot_ops_role` operations account; not injected into business services |
| Silo | `iboot_file` | File service | `iboot-files` bucket only |
| Silo | `iboot_job` | Backup jobs | `iboot-files` bucket only |
| Silo | `iboot_ai` | AI service | `iboot-ai` bucket only |
| Silo | root account | `silo-init`, Thanos, operations | Not injected into business services |
| Neo4j | `neo4j` | AI graph capability | Community single account; password injected from `NEO4J_PASSWORD`, Compose fails when missing |

The shared account `iboot_app` has been deleted; service account names replace `-` with `_` in the
service name (such as `iboot-system` → `iboot_system`). Each service's passwords on the three component
classes come from `MYSQL_<SERVICE>_PASSWORD`, `REDIS_<SERVICE>_PASSWORD` and `NACOS_<SERVICE>_PASSWORD`,
and must not reuse the same value.

Since B6, Nacos configuration is isolated by service namespace: each service has an `iboot-<service>`
namespace and an independent role and can read/write only its own namespace; `public` keeps service
registration, subscription and public configuration. Services point `spring.cloud.nacos.config.namespace`
at their own namespace, while `discovery` still uses public.

Since B5.13, MySQL write privileges are granted after table creation by `scripts/mysql-table-grants.tsv`
and `scripts/mysql-grants-init.sh`; account-creation scripts no longer grant database-level DML. Seata
participants `system`/`workflow` additionally have DML on the shared `undo_log`; Redis key patterns are
maintained in the compose ACL user definitions.

MySQL and Redis already require business clients to present workload certificates: MySQL service
accounts are bound to `REQUIRE SUBJECT '/CN=iboot-<service>'`, and Redis enables `tls-auth-clients yes`;
database passwords/ACLs remain the second authentication factor.
Since B6, Silo enables `MINIO_IDENTITY_TLS_ENABLE=on`: the file/AI services call
`AssumeRoleWithCertificate` with their per-service PKCS12, and Silo maps the certificate CN
(`iboot-file`/`iboot-ai`) to the same-named bucket policy and issues short-lived credentials; locally,
`MINIO_IDENTITY_TLS_URI_SAN_SCHEME=disabled` keeps compatibility with existing CN policies, and it can be
switched to URI SAN mapping when the SAN is SPIFFE.
Compose injects `/certs/client.p12` in container mode; in host mode `dev-init.sh` injects
`docker/certs/services/<service>.p12` and sets `IBOOT_<SVC>_SILO_CLIENT_CERT_ENABLED=true`.
The Nacos HTTP API still keeps **server TLS + account/token** and is registered as an explicit exception;
Nacos gRPC additionally uses per-service client certificates (§18.5).

### 13.2 Initialization

```bash
# Host development
scripts/dev-init.sh
# Or run separately
docker compose -f docker/docker-compose.yml run --rm --no-deps mysql-users-init
docker compose -f docker/docker-compose.yml run --rm --no-deps nacos-init
docker compose -f docker/docker-compose.yml run --rm --no-deps silo-init
scripts/sentinel-init.sh --verify
```

- On the first startup of an empty MySQL data volume, `/docker-entrypoint-initdb.d/20-init-accounts.sh` deletes `root@'%'` and creates `iboot_migrator` and `iboot_provisioner`; for an existing volume run `docker exec iboot-mysql /scripts/mysql-init-accounts.sh` manually.
- `mysql-users-init` idempotently creates/updates the eight service accounts and `iboot_exporter` as `iboot_provisioner`, and deletes the shared `iboot_app`.
- `nacos-init` sets the `nacos` administrator password on first run, then creates/updates the `iboot` operations account and the ten service accounts.
- `silo-init` pre-creates the `thanos`, `iboot-files` and `iboot-ai` buckets and creates the three bucket-level service accounts.
- In full Docker deployment, `db-init` depends on these initialization jobs; in host development `dev-init.sh` runs them explicitly.

### 13.3 Credentials

The root `.env` must provide:

```text
MYSQL_SYSTEM_PASSWORD=          # Data-service MySQL passwords, 8
MYSQL_WORKFLOW_PASSWORD=
MYSQL_FILE_PASSWORD=
MYSQL_NOTIFY_PASSWORD=
MYSQL_JOB_PASSWORD=
MYSQL_MONITOR_PASSWORD=
MYSQL_AUTH_PASSWORD=
MYSQL_AI_PASSWORD=
REDIS_SYSTEM_PASSWORD=          # Data-service Redis passwords, 8
REDIS_WORKFLOW_PASSWORD=
REDIS_FILE_PASSWORD=
REDIS_NOTIFY_PASSWORD=
REDIS_JOB_PASSWORD=
REDIS_MONITOR_PASSWORD=
REDIS_AUTH_PASSWORD=
REDIS_AI_PASSWORD=
NACOS_SYSTEM_PASSWORD=          # Nacos passwords for the ten services
NACOS_WORKFLOW_PASSWORD=
NACOS_FILE_PASSWORD=
NACOS_NOTIFY_PASSWORD=
NACOS_JOB_PASSWORD=
NACOS_MONITOR_PASSWORD=
NACOS_AUTH_PASSWORD=
NACOS_AI_PASSWORD=
NACOS_GATEWAY_PASSWORD=
NACOS_OPS_PASSWORD=
MYSQL_ROOT_PASSWORD=
MYSQL_MIGRATOR_PASSWORD=
MYSQL_PROVISIONER_PASSWORD=
MYSQL_EXPORTER_PASSWORD=
REDIS_EXPORTER_PASSWORD=
SILO_ROOT_USER=
SILO_ROOT_PASSWORD=
SILO_FILE_ACCESS_KEY=
SILO_FILE_SECRET_KEY=
SILO_JOB_ACCESS_KEY=
SILO_JOB_SECRET_KEY=
SILO_AI_ACCESS_KEY=
SILO_AI_SECRET_KEY=
NACOS_USERNAME=
NACOS_PASSWORD=
NACOS_ADMIN_PASSWORD=
NACOS_AUTH_TOKEN=
```

- Each service's password is used for its MySQL, Redis and Nacos; production may override them separately, while local development does not split three sets.
- When any variable is missing, `dev-init.sh` or `docker compose` fails before startup.
- Passwords are not written into images, compose defaults or version control; regression output does not print them.
- `NACOS_SERVER_ADDR` must include `https://`, otherwise the Nacos client calls the TLS port in plaintext and login fails.

### 13.4 Acceptance

```bash
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/middleware-auth.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/regress.sh
```

`middleware-auth.sh` gathers evidence from the middleware side: MySQL `information_schema.processlist` must
show the eight service accounts, Redis `CLIENT LIST` must distinguish services, Nacos logs in account by
account and reads configuration, and Silo uses the file/AI accounts to verify cross-bucket denial. It also
checks that each service process holds only its own `MYSQL_*`/`REDIS_*`/`NACOS_*` identity, with no root or
management passwords.

Coverage:

- MySQL: each of the eight service accounts can query and is denied DDL; the exporter cannot write business databases; wrong passwords fail.
- Redis: each of the eight service accounts can `PING`; unauthenticated connections, the `default` user and wrong passwords are rejected; the exporter can read `INFO` but not write.
- Silo: `minioadmin` is rejected; file/backup accounts can read the file bucket and the AI account can read the AI bucket, while cross access fails.
- Nacos: all ten service accounts log in and read configuration one by one; anonymous management requests are rejected; `sentinel-init` fails when credentials are missing.
- Process environment: each service holds only its own `MYSQL_*`/`REDIS_*`/`NACOS_*` and dedicated Silo credentials.

The MySQL administrative surface is also converged: `root@'%'` is deleted, and root exists only in the
MySQL container loopback (`localhost` / `127.0.0.1`) for first bootstrap; `iboot-db-init` uses
`iboot_migrator` (DDL/DML on the `iboot` database only), and account/table-grant initialization uses
`iboot_provisioner` (create/alter accounts and grant existing business privileges, but cannot gain global
administration). Neither is injected into business services. `middleware-auth.sh` asserts: root login from
non-loopback fails, the migration account cannot create accounts, the provisioner cannot grant
`ALL ON *.*` or `FILE`, and the three initialization containers carry no root password. An existing data
volume can complete the same bootstrap by running
`docker exec iboot-mysql /scripts/mysql-init-accounts.sh` in the container.

### 13.5 Boundaries

- Redis per-service users have equivalent privileges (`~*`, `+@all`); identities are distinguishable but this is not key-level isolation.
- The ten Nacos service accounts have equivalent privileges (all bound to `iboot_role`); identities are distinguishable but this is not resource-level isolation.
- Nacos console authentication remains disabled locally; the portal no longer embeds it, and the entry card opens it in a new tab. It must be enabled outside local, and the portal by default shows only accounts and password sources.
- Neo4j uses a single account injected from the environment; the Community edition cannot divide users by service, so it cannot claim workload identity.
- Seata 2.6.0 has no native TLS/authentication; only workflow/system join the `tx` network, and 8091 is published only on loopback. This path is an explicit exception and is not counted in mTLS coverage.
- Neo4j's `NEO4J_AUTH` takes effect only on the first startup of an empty data volume. With an existing `neo4j_data` volume, changing `NEO4J_PASSWORD` does not change the in-database password; stop Neo4j and run `neo4j-admin dbms set-initial-password <new password>`, or delete and recreate the graph profile's data volume (graph data can be re-synced from business data).
- Sentinel console login, RocketMQ ACL and Seata authentication are outside B4.3; Kafka SASL and Redis ACL were completed in B4.6 of this guide.

## 14. Defaults, Accounts and Certificate Alert Wrap-Up (B4.4)

B4.4 handles the remaining defaults and operational gaps from the B4.3 audit without changing the TLS
topology.

### 14.1 Dedicated Elasticsearch Accounts

After ES becomes healthy, `es-users-init` idempotently creates six accounts, and business containers no
longer hold the `elastic` password:

| Account | Purpose | Permissions |
|---|---|---|
| `iboot_ai` | AI knowledge base | Read/write `iboot-kb-chunk-*`, create indices |
| `iboot_notify` | Notification content index | Read/write `iboot-content-*`, create indices |
| `iboot_monitor` | Runtime log queries | `iboot-logs-*` read-only |
| `iboot_grafana` | Grafana log data source | `iboot-logs-*` read-only |
| `iboot_logstash` | Log writes | `iboot-logs-*` write, create indices |
| `iboot_exporter` | Metrics export | Cluster and index read-only monitoring |

- Passwords are injected from `ES_*_PASSWORD`; `ELASTIC_PASSWORD` enters only `es-users-init`, ES/Kibana initialization and operations scripts.
- Compose explicitly clears `ELASTIC_PASSWORD` and other services' ES passwords in business services, preventing privilege exposure when the whole `.env` is mounted.

### 14.2 Grafana and Neo4j Defaults

- Grafana's anonymous role drops from `Admin` to `Viewer`, and the admin password becomes the required `GRAFANA_ADMIN_PASSWORD`; anonymous users cannot change data sources or call management APIs. With an existing `grafana_data` volume, environment variables do not override the old admin password in the database; run `docker exec iboot-grafana grafana cli admin reset-admin-password <new password>`.
- The Neo4j password becomes the required `NEO4J_PASSWORD`; `.env.example` keeps only a local placeholder. For changing the password on an existing data volume, see §13.5 of this guide.

### 14.3 Certificate Expiry Alerts

- `blackbox-exporter` probes `iboot-system:8080` with the local CA (through `host.docker.internal` in host mode) and exposes `probe_ssl_earliest_cert_expiry`.
- `tls-alerts` rules: warning with 30 days remaining, critical with 7 days, warning when the probe fails.
- Server certificates are split per service, but the ten certificates are generated in the same batch with the same expiry, so one probe target still suffices; if certificates with different validity are introduced later, add probe targets per certificate.

Verification:

```bash
scripts/regress/tls-cert-monitor.sh
curl -s 'http://127.0.0.1:9090/api/v1/query?query=probe_ssl_earliest_cert_expiry{job="tls-cert"}'
```

### 14.4 Plaintext Default Address Audit

`scripts/regress/plaintext-audit.sh` scans application configuration and Grafana data sources; any `http://`
hit not registered in `scripts/regress/plaintext-allowlist.txt` fails. Current exception:

- CLI loopback OAuth callback (RFC 8252, carries no business data).

The allow-list may only shrink; new entries must state their purpose, why encryption is impossible, and
their future disposition in review.

### 14.5 Boundaries

- Prometheus and Thanos plaintext paths converged to TLS in B4.7; Sentinel Dashboard converged to HTTPS in B5.11 as well.
- Grafana anonymous read-only depends on the Viewer role; if Explore permissions are unavailable, follow the fallback in `design.md` and do not revert to anonymous Admin.
- This batch excludes service-to-service mTLS, mandatory RocketMQ TLS, Seata authentication and Kafka SASL.

## 15. Tempo TLS (B4.5)

Tempo's OTLP/HTTP (4318), OTLP/gRPC (4317) receive ports and query HTTP (3200) accept TLS only, reusing the
local leaf certificate.

- `docker/tempo/tempo.yaml` uses `server.http_tls_config` for 3200 HTTPS and configures `tls` on both OTLP receivers.
- 9095 is Tempo's in-process frontend↔querier gRPC port and is not published to the host; enabling `grpc_tls_config` breaks internal calls, so it stays plaintext and is registered as a boundary.
- The application `TEMPO_OTLP` and the Grafana `Tempo` data source both use `https://`; Grafana verifies with `/certs/rootCA.pem` through `tlsAuthWithCACert`.
- Two Tempo entries were removed from the plaintext allow-list; after B4.7 only the CLI loopback callback remains.

Verification:

```bash
echo | openssl s_client -connect localhost:3200 -CAfile docker/certs/ca/rootCA.pem
curl --cacert docker/certs/ca/rootCA.pem https://localhost:3200/status
scripts/regress/internal-tls.sh
scripts/regress/trace-chain.sh <traceId> --tempo https://localhost:3200
```

Rollback: restore the previous Tempo configuration and compose, rebuild Tempo, and change `TEMPO_OTLP` and
the Grafana data source back to HTTP; there is no runtime plaintext fallback switch.

## 16. Kafka and Redis Account Authentication (B4.6)

B4.6 adds client identity on top of TLS: Kafka moves from "encrypted only" to "authentication + topic
authorization", and Redis moves from the default user to named ACL accounts.

### 16.1 Kafka SASL and ACL

| Account | Purpose | Permissions |
|---|---|---|
| `iboot_log` | Log production for the ten deployable services | Write `iboot-logs` |
| `iboot_logstash` | Logstash log consumption | Read `iboot-logs` and the `iboot-logstash` consumer group |
| `iboot_tools` | `kafka-init`, health checks and operations | Superuser |
| `broker` | Inter-node communication | Superuser |

- Both client listeners use `SASL_SSL` + `PLAIN`; `StandardAuthorizer` denies by default when no ACL matches.
- `kafka-init` creates the topic as `iboot_tools` and writes the minimal producer/consumer ACLs; repeated runs are idempotent.
- Passwords may contain only letters, digits, `-` and `_` to avoid JAAS parsing ambiguity; passwords are injected from `KAFKA_*_PASSWORD`.

### 16.2 Redis ACL

| Account | Purpose | Permissions |
|---|---|---|
| `iboot_<service>` | Eight data services | All commands; an independent password per service |
| `iboot_exporter` | redis-exporter and health checks | Read-only and monitoring commands; cannot write |

- The `default` user is disabled; services authenticate with `spring.data.redis.username=${REDIS_USERNAME}`, set to their own `iboot_<service>`.
- The exporter uses `REDIS_USER=iboot_exporter` and a separate password.
- ACLs are restored from startup arguments without extra files and take effect automatically after container rebuilds.

Verification:

```bash
scripts/regress/middleware-auth.sh
scripts/regress/log-search-tls.sh
scripts/regress/log-pipeline.sh
```

Rollback: restore the old compose and images and rebuild Kafka/Redis; Kafka ACL metadata remains but has
no effect with the Authorizer off; restoring Redis's `--requirepass` startup argument returns to the default
user mode.

## 17. Observability Console TLS (B4.7)

The HTTP entries of Grafana, Prometheus, Alertmanager, Thanos Query and Kibana provide HTTPS only, reusing
the local leaf certificate.

- Prometheus/Alertmanager load `tls_server_config` through `--web.config.file`, and Thanos Query through `--http.config`.
- Grafana uses `[server] protocol=https`; Kibana uses `SERVER_SSL_ENABLED=true`.
- Grafana's Prometheus/Thanos data sources, Thanos sidecar to Prometheus, and Prometheus to Alertmanager all use HTTPS + the local CA.
- The five console addresses in `sys_config` are migrated to `https://` by `V16__observability_https_urls.sql`.
- Sentinel Dashboard uses HTTPS and requires login (B5.11).

Verification:

```bash
scripts/regress/observability-tls.sh
scripts/regress/tls-cert-monitor.sh
scripts/regress/regress.sh
```

Rollback: restore the previous Compose/configuration and pre-migration console addresses, and rebuild the
observability components; there is no runtime plaintext fallback switch.

## 18. Service-to-Service mTLS (B5.2)

B5.2 enables mutual TLS on top of B5.1's per-service certificates: service ports require client
certificates, and callers prove identity with their own workload certificates.

### 18.1 Server Side

- All three `iboot-tls.yml` copies (kernel, gateway, ops) set `server.ssl.client-auth=need`; the truststore still comes from the `iboot` bundle's local CA.
- Service certificate EKUs are `serverAuth,clientAuth`; when an old certificate lacks `clientAuth`, `tls-init.sh` re-signs it automatically.
- Service container health checks still do only TCP liveness, without a TLS handshake, avoiding false negatives from missing certificates.

### 18.2 Caller Identity

| Caller | Client certificate |
|---|---|
| Ten deployable services | Their own `services/<service>.pem` (Spring HTTP clients use the `iboot` bundle automatically) |
| Gateway | `services/iboot-gateway.pem`; additionally sets the Gateway `httpclient.ssl.ssl-bundle` |
| Portal nginx | `portal.pem`, through `proxy_ssl_certificate` |
| Portal Vite (host) | `portal.pem`, through `http-proxy`'s `cert` / `key` |
| Prometheus | `clients/prometheus.pem`, in the scrape job's `tls_config` |
| blackbox | `clients/blackbox.pem`, in the `https_cert` module's `tls_config` |
| Regression scripts | `portal.pem` (playing the legitimate portal caller) |

### 18.3 Acceptance

```bash
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/internal-tls.sh
REG_CACERT="$PWD/docker/certs/ca/rootCA.pem" scripts/regress/regress.sh
```

`internal-tls.sh` adds:

- Every service port must fail without a client certificate;
- Every service certificate has both `SSL server` and `SSL client` purposes;
- Every service certificate can complete a handshake as a client;
- The portal certificate can access service ports as a client.

### 18.4 Troubleshooting

```bash
# Access a service health check with a client certificate
curl --cacert docker/certs/ca/rootCA.pem \
  --cert docker/certs/portal.pem --key docker/certs/portal-key.pem \
  https://localhost:8080/actuator/health

# Inspect server certificate purposes
openssl x509 -in docker/certs/services/iboot-system.pem -noout -purpose
```

On `certificate required`, `handshake failure` or curl `000`, first confirm the client certificate is signed
by the local CA and not expired, then check whether `IBOOT_TLS_CERT_FILE` / `IBOOT_TLS_KEY_FILE` point at
the current service's files.

### 18.5 Boundaries

- Servers already authorize by path using SPIFFE ID (CN fallback, B5.4/B5.8); since B6, host development retrieves SPIRE SVIDs for the ten services by default through `dev-init.sh` (`IBOOT_SVID_ENABLED=true`), and full Compose mode retrieves SVIDs through a per-service sidecar into a named volume; `IBOOT_SVID_ENABLED=false` falls back to mkcert leaf certificates.
- The Nacos registration client now uses each service's own `services/iboot-<service>.pem` (Docker mounts it at `/certs/nacos-client.pem`); the Nacos Server verifies only the trust chain and does not authorize resources by certificate subject, so the certificate is for identity attribution, not resource-level isolation.
- The certificate probe still reflects the expiry of same-batch leaf certificates through one service endpoint; add probes before splitting different validity periods.

## 19. RocketMQ TLS-only and Seata Exception (B5.3)

B5.3 closes two unclosed paths: the RocketMQ application entry accepts TLS only; Seata, lacking native
TLS/authentication, is registered as an explicit exception with dedicated network isolation.

### 19.1 RocketMQ

- A new `rocketmq-tls` (nginx `stream` + `ssl_preread`) is the only application entry: it passes TLS ClientHello through to `rocketmq-proxy:8081` and closes non-TLS connections. TLS still completes end to end between client and Proxy.
- RocketMQ NameServer, Broker, Proxy and init jobs join only the `mq` network; `rocketmq-tls` joins both `app` and `mq`. Applications connect to `rocketmq-tls:8081`, hosts to `localhost:18081`.
- The Proxy's native 8080/8081 are no longer published to the host; the `18080` mapping is removed.
- Client-side server certificate verification is provided by the B5.12 compatibility layer (see §26); ACL and caller identity are in §22. The path is still not mTLS: clients have no certificate identity.

Verification:

```bash
scripts/regress/log-search-tls.sh
scripts/regress/exposure.sh
```

You should see the RocketMQ TLS handshake succeed, plaintext connections fail, and application containers
unable to connect directly to `rocketmq-proxy:8081`.

### 19.2 Seata

Seata 2.6.0 has no native transport TLS/authentication; this batch does not add a TLS terminator, and
instead:

- `seata-server` joins only the `tx` network; only `iboot-workflow` and `iboot-system` join `tx`.
- 8091 continues to bind host `127.0.0.1` only; other services cannot resolve or connect to `seata-server:8091`.
- Business-side calls remain protected by service mTLS (B5.2) and `X-Internal-Token`; the Seata TC control plane itself is the exception.
- Residual risk: a compromised workflow/system can still interfere with TC; review triggers are native Seata TLS/authentication or a service mesh.
- This path is not counted in mTLS coverage, and documentation and regression must not describe it as zero trust.

Verification:

```bash
scripts/regress/seata.sh
scripts/regress/seata-tcc.sh
scripts/regress/exposure.sh
```

`exposure.sh` should show workflow/system can reach Seata 8091 while `iboot-file`/`iboot-ai` cannot.

### 19.3 Rollback

- RocketMQ: restore the Proxy's `18080/18081` mappings and the `rocketmq-proxy:8081` endpoint, and remove `rocketmq-tls`; networks may remain.
- Seata: move `seata-server` back to `data` and remove the `tx` network from system/workflow; 8091 loopback publishing is unchanged.

## 20. Service-to-Service Authorization (B5.4)

B5.2 answers "who is calling"; B5.4 further restricts "which paths this caller may access". Authorization
applies only to service-to-service requests; user-API permissions are still decided by JWT and method-level
permissions.

### 20.1 Identity and Filters

- Identity comes first from the client certificate URI SAN already verified by the local CA (`spiffe://iboot.local/service/<name>` or `/client/<name>`), falling back to Subject CN when no SPIFFE ID is present: service certificates use the service name as CN, the portal uses `iboot-portal`, and probes use `prometheus` / `blackbox`.
- The shared module `iboot-service-authz` provides Servlet and WebFlux filters:
  - The 8 Servlet services register through `iboot-kernel` at the highest priority, before Spring Security;
  - The gateway registers a WebFlux filter that runs before routing;
  - The operations console registers a Servlet filter that runs before Basic authentication.
- A matching rule with a caller outside the allow-list returns 403 `{"code":403,"message":"调用方无权访问"}` and never enters business logic.

### 20.2 Call Matrix

Common rules (all three `iboot-tls.yml` copies):

| Path | Allowed callers |
|---|---|
| `/actuator/**` | `iboot-ops`, `prometheus`, `blackbox`, `iboot-portal` |
| `/oauth2/jwks` | All `iboot-*` services, gateway, portal |
| `/oauth2/**`, `/.well-known/**`, `/login`, `/connect/**` | Gateway, portal |
| `/sba/**`, `/instances/**`, `/applications/**` | Portal |
| `/druid/**` | Portal |
| Swagger/OpenAPI paths (`/swagger-ui/**`, `/v3/api-docs/**` and more) | Portal, gateway |

Service-specific rules (`extra-rules` in `application.yml`, matched before common rules):

| Service | Rules |
|---|---|
| system | `/internal/leave/quota/**` → workflow; `/api/auth/scope` → file/monitor/job/ai/gateway; `/api/user/**`, `/api/log/login/**`, `/api/dept/**`, `/api/menu/**`, `/api/role/**` → ai/gateway; `/druid/**` → gateway; `/api/**` → gateway |
| notify | `/internal/notifications/**` → workflow; `/druid/**` → gateway; `/api/**` → gateway |
| job | `/api/monitor/backup/**` → ai/gateway; `/druid/**` → gateway; `/api/**` → gateway |
| file/monitor/workflow/auth | `/druid/**` → gateway; `/api/**` → gateway |
| ai | `/api/**` → gateway |
| gateway | `/console/**` → portal; `/api/**` → portal |
| ops | No extra rules; relies on common `/sba`, `/actuator` |

### 20.3 Switches and Defaults

```yaml
iboot:
  security:
    service-authorization:
      enabled: ${IBOOT_SERVICE_AUTHORIZATION_ENABLED:false}
```

- Disabled by default so unit-test slices do not fail for lack of client certificates.
- The Docker public environment and `dev-init.sh` explicitly set it to `true`; the host plaintext troubleshooting mode defaults to off together with internal TLS.
- Paths not covered by rules keep existing JWT/allow-list semantics.

### 20.4 Acceptance

```bash
scripts/regress/service-authz.sh
scripts/regress/regress.sh
```

`service-authz.sh` covers:

- Allowed: portal→gateway, portal→Actuator/docs, portal→gateway console channel, Prometheus/blackbox→Actuator, SBA→Actuator, AI→system user APIs, file→scope, workflow→internal;
- Denied: file→gateway API, file→gateway console channel, portal→module Druid, file→system user API/Actuator/docs/internal, file→gateway Actuator.

### 20.5 Boundaries and Rollback

- Path-level workload authorization only; it does not replace user permissions, method-level `@PreAuthorize` or data scope.
- It does not use source IP, subnet or request headers; certificate SPIFFE ID is the preferred identity, and CN is only a compatibility fallback for old certificates.
- Rollback: set `IBOOT_SERVICE_AUTHORIZATION_ENABLED` to `false` and rebuild the services; rules and code may remain.
- When adding a service or caller, update `extra-rules` and the minimal cases in `service-authz.sh` together.

## 21. Per-Service Middleware Identity (B5.5)

B4.3 solved "middleware needs authentication"; B5.5 solves "which service is authenticated". Previously
MySQL/Redis shared `iboot_app`, Nacos shared `iboot`, and file/AI shared the Silo root account, so
middleware connection lists and audits could not be attributed to services; the workload's mTLS identity
stopped at the data plane.

### 21.1 Identity Matrix

| Layer | Identity source | Permissions |
|---|---|---|
| HTTP service-to-service | Client certificate SPIFFE ID (CN fallback, B5.2/B5.4/B5.8) | Path-level caller allow-list |
| MySQL | `iboot_<service>` | DML on the `iboot` database; no DDL |
| Redis | `iboot_<service>` | Named ACL, all commands |
| Nacos | `iboot_<service>` | `iboot_role` configuration read/write |
| Silo | `iboot_file` / `iboot_job` / `iboot_ai` | Read/write on their own buckets |

The service-name to account-name mapping is fixed: replace `-` with `_`, for example `iboot-workflow` →
`iboot_workflow`.

### 21.2 Injection

- Docker: `x-app-env` first clears all per-service passwords and root credentials, and each service block injects only its own `MYSQL_*`, `REDIS_*` and `NACOS_*`; file, backup and AI inject `SILO_FILE_*`, `SILO_JOB_*` and `SILO_AI_*` respectively.
- Host: `dev-init.sh` uses `env -u` to remove other services' `MYSQL_*`/`REDIS_*`/`NACOS_*` passwords and root credentials, then injects the current service's identity.
- Legacy shared-account password variables may remain during migration but must stay unused; regression asserts service process environments do not contain other services' credentials.

### 21.3 Acceptance

```bash
bash scripts/regress/middleware-auth.sh
bash scripts/regress/regress.sh
```

Identity-matrix cases cover:

- MySQL processlist shows the eight `iboot_<service>` accounts and no `iboot_app` connection or account;
- Redis `CLIENT LIST` user tags distinguish services and contain no `iboot_app`;
- All ten Nacos service accounts log in and read configuration one by one;
- Silo file/backup accounts can read the file bucket and the AI account can read the AI bucket, while cross access is denied;
- Each service process environment contains only its own identity, with no root or other services' passwords.

### 21.4 Boundaries

- B5.13 completed table-level/key-level authorization: MySQL write privileges are granted per table, and Redis is restricted by prefix; monitor key-space browsing is an explicit exception.
- Each service uses independent passwords on MySQL/Redis/Nacos (`MYSQL_*`, `REDIS_*`, `NACOS_*`) and can rotate per component; regression asserts the three password classes differ, and using the same password across components fails authentication.
- Kafka log accounts remain separated by purpose (production/consumption/operations); Neo4j Community remains single-account.
- The shared-database table-level read-only contract is unchanged, see [docs/zh/23](<./23-microservice-foundation-guide.md>) §11.12 of that guide.

## 22. RocketMQ ACL (B5.6)

B5.3 guaranteed only entry encryption and did not answer "who may publish, who may consume". B5.6 enables
ACL 2.0 on Broker and Proxy, giving workflow and notify their own access keys and restricting the operations
account to initialization and troubleshooting paths.

### 22.1 Accounts and Permissions

| Account | Purpose | Permissions |
|---|---|---|
| `iboot_rocketmq` | Broker/Proxy initialization, `mqadmin`, troubleshooting | SUPER; not injected into business services |
| `iboot_workflow` | Approval notification production | `PUB` on `Topic:iboot-notification` |
| `iboot_notify` | Notification consumption | `SUB` on `Topic:iboot-notification` and `%RETRY%iboot-notify-consumer`; `SUB` on `Group:iboot-notify-consumer` |

- The Broker enables `aclEnable`, authentication and authorization; metadata uses the Local Provider and persists in the `rocketmq_auth_data` volume.
- The Proxy verifies callers through Broker metadata; `enableAclRpcHookForClusterMode=true` is used for cluster-mode gRPC verification.
- Credentials are injected from the environment; entry scripts generate `broker.conf`, `rmq-proxy.json` and `tools.yml`; the repository stores no passwords.
- Topic initialization and ACL initialization both use the `tools.yml` generated for the operations account, not image-default credentials.

### 22.2 Acceptance

```bash
bash scripts/regress/rocketmq-acl.sh
bash scripts/regress/regress.sh
```

`rocketmq-acl.sh` covers:

- The operations account can list users and ACLs; workflow/notify accounts exist with correct authorization entries;
- workflow can publish to `iboot-notification`; notify cannot publish;
- notify has consumer-group and topic authorization; workflow cannot consume;
- Missing and wrong credentials are rejected;
- The image's default `tools.yml` cannot manage the Broker.

### 22.3 Boundaries and Rollback

- Server certificate verification is provided by the B5.12 compatibility layer; ACL still only handles caller identity and does not constitute mTLS.
- NameServer authentication is not enabled; it serves only Broker/Proxy route queries and is not on the application entry path.
- Rollback: remove the Broker/Proxy ACL configuration and `rocketmq-acl-init`; client credential fields may remain empty.

## 23. Exporter mTLS and Certificate Rotation (B5.7)

B5.7 tightens the metrics collection path from "plaintext inside the container network" to HTTPS + client
certificates and provides a repeatable certificate rotation entry.

### 23.1 Exporter mTLS

- `mysql-exporter`, `node-exporter` and `elasticsearch-exporter` use exporter-toolkit `--web.config.file`: `client_auth_type: RequireAndVerifyClientCert`, with the local root CA.
- `redis-exporter` uses native `--tls-server-cert-file/key-file/ca-cert-file` with TLS 1.2 minimum.
- The four exporters each use a dedicated server certificate (`docker/certs/services/<name>.pem`, serverAuth only).
- Prometheus uses `clients/prometheus.pem` as the client identity, with scrape configuration HTTPS + CA + client certificate + `server_name`.
- Exporters are not published to the host; regression gathers evidence with a temporary curl container inside the corresponding Docker network.

Acceptance:

```bash
scripts/regress/exporter-mtls.sh
scripts/regress/regress.sh
```

You should see 200 for all four exporters with a certificate, 400 for plaintext, failures without a client
certificate and with the wrong CA, and `up=1` for Prometheus's four scrape targets.

### 23.2 Certificate Rotation

```bash
scripts/tls-rotate.sh --check                  # Check only; fail with non-zero exit
scripts/tls-rotate.sh --rotate --restart none  # Explicitly re-sign without restarting
scripts/tls-rotate.sh --rotate --restart docker
scripts/tls-rotate.sh --rotate --restart host
```

- Normal startup only issues missing exporter certificates and does not re-sign existing service certificates; `--rotate` calls `tls-init.sh --force`.
- Docker restart runs `up -d --force-recreate` on currently running compose services; if a Compose SVID stack is detected (`docker-svid-*` containers exist), `--restart docker|rolling` delegates to `docker-svid-refresh.sh`, preventing services from reverting to mkcert certificates after a rebuild from the base compose. Host restart calls `dev-init.sh --stop` and then starts.
- Periodic scheduling is installed from a separate entry and not coupled to normal startup:

```bash
scripts/tls-rotate-schedule.sh --install --restart=docker  # Daily check; only re-sign and rebuild current Docker services on failure
scripts/tls-rotate-schedule.sh --install --restart=host    # Host process scenario
scripts/tls-rotate-schedule.sh --install --scheduler docker --restart=api  # Containerized scheduling, no host cron/systemd
scripts/tls-rotate-schedule.sh --status --scheduler docker
scripts/tls-rotate-schedule.sh --uninstall --scheduler docker
scripts/tls-rotate-schedule.sh --print                     # Only print what would be installed
```

- Prefer a systemd user timer; fall back to the current user's crontab when unavailable. The default run time is `03:30` daily.
- The systemd user unit's `PATH` is fixed at install time so SDKMAN/JDK `keytool` is visible to the timer; rerun `--install` after the JDK path changes.
- The repository and development machines do **not** write a systemd timer or crontab by default; the first deployment must run `--install` on the target host.
- `--scheduler docker` uses the compose `tls-rotate` profile: it checks daily inside the container and restarts certificate-using business containers through the Docker API, without writing persistent host tasks. This mode starts a long-running container and mounts the Docker socket; it is a local/containerized development option that must be explicitly approved by the maintainer before installation.
- One-off verification (no long-running scheduler): run `docker/tls-rotate/entrypoint.sh` with `TLS_ROTATE_RUN_ONCE=1`; it executes `--run-now` once and exits.
- The timer first runs `--check`: on success it only logs and does not touch certificates; only failure triggers `--rotate --restart=<scope>`.
- The default is `--restart=none`; automatic activation requires explicitly choosing `docker`, `api` or `host`.
- Logs go to `logs/tls-rotate.log`, with a directory lock preventing concurrent re-signing.

### 23.3 Boundaries

- Covers only Prometheus → exporter; Grafana/Thanos/Kibana internal calls keep the existing HTTPS.
- Scheduling only checks leaf certificates, re-signs and restarts by scope; CA rotation is in §23.4, and Docker environments can use `--restart rolling` to rebuild one by one.
- In multi-host scenarios install scheduling on each host (`tls-rotate-schedule.sh --install` and `svid-refresh-schedule.sh --install`) and inspect with `--status`; `tls-ca-orchestrate.sh` only orders "each host executes by stage" and does not provide a centralized scheduling service.
- Dashboard's reverse-probe command port 8719 remains HTTP, used only inside the Docker network and not published to the host.

### 23.4 CA Rotation and Rolling Release

CA rotation has three phases to avoid services rejecting each other during the switch:

```bash
scripts/tls-ca-rotate.sh --prepare  --restart rolling   # Generate a new CA; bundle=old+new; leaves still signed by the old CA
scripts/tls-ca-rotate.sh --activate --restart rolling   # Switch signing to the new CA and re-sign all leaves; bundle=new+old
scripts/tls-ca-rotate.sh --finalize --restart rolling   # Keep only the new CA in the bundle; retire the old CA
scripts/tls-ca-rotate.sh --rollback [--restart rolling] # In prepared/activated, return to the previous CA
scripts/tls-ca-rotate.sh --status                       # Show phase, bundle certificate count, signing CA, leaf issuers, rollback availability
```

- `prepare` must precede `activate`: all services must first load a bundle trusting both old and new CAs before accepting leaves signed by the new CA.
- `activate` calls `tls-init.sh --force` to re-sign all leaf certificates; `finalize` rebuilds trust stores and runtime copies.
- `--rollback` aborts a phase:
  - `prepared`: discard the next CA and restore the trust bundle to the previous CA; leaves are unchanged.
  - `activated`: restore the previous CA as signer and re-sign all leaves, converging the bundle to the previous CA.
  - After `finalized` the old CA is retired and the script refuses automatic rollback; restore from backup or run a new rotation.
  - After rollback, `--status` shows `rollback=unavailable` and the state returns to `initial`.
- `--restart rolling` rebuilds services one by one through compose `up -d --no-deps --force-recreate` and waits for healthy/running; `--restart docker` rebuilds at once, `--restart api` restarts through the Docker API, and `--restart host` restarts host processes. If this is a Compose SVID stack, `docker`/`rolling` delegates to `docker-svid-refresh.sh` to re-fetch SVIDs before rolling restart.
- The default is `--restart none`, changing files only; production/multi-host environments should execute by stage on every host, running `prepare` on all hosts before `activate`. Cross-host orchestration entry:

```bash
scripts/tls-ca-orchestrate.sh --hosts h1,h2 --checklist          # Print the full runbook
scripts/tls-ca-orchestrate.sh --hosts h1,h2 --install-schedules   # Dry-run print install commands
scripts/tls-ca-orchestrate.sh --hosts h1,h2 --install-schedules --execute
scripts/tls-ca-orchestrate.sh --hosts h1,h2 --status --execute    # Aggregate the three inspections
scripts/tls-ca-orchestrate.sh --hosts h1,h2 --stage prepare --execute
# After prepare completes on all hosts, activate, then finalize
```

  The script is dry-run by default; only `--execute` runs over SSH; it stops on the first host failure, and
  the failed host can use `tls-ca-rotate.sh --rollback` to return to the previous CA.
- Regression `scripts/regress/ca-rotation.sh` runs the three phases in a temporary certificate directory, checking bundle counts and leaf issuers without touching the running stack.
- If SPIRE SVIDs are enabled, after `finalize` run `scripts/spire-svid-sync.sh --refresh --restart <scope>` to merge the SPIRE CA back into the trust bundle, preventing services from no longer trusting SVIDs after restart.

## 24. SPIFFE Workload Identity (B5.8)

B5.8 moves workload identity from the display field CN to the SPIFFE URI SAN: the certificate itself
carries a structured identity, the authorization layer reads it first, and CN is only a compatibility
fallback for old certificates.

### 24.1 Identity Format

| Certificate | SPIFFE ID |
|---|---|
| Service | `spiffe://iboot.local/service/<service>` |
| Probe client | `spiffe://iboot.local/client/<name>` |
| portal / exporter | `spiffe://iboot.local/service/<name>` |

- The URI SAN and CN must match; `scripts/tls-init.sh --check` verifies both.
- The trust domain is fixed to `iboot.local`; switching requires changing both `tls-init.sh` and the Java parser.
- Authorization rules still use service names and do not bind certificate serial numbers or validity.

### 24.2 Resolution Order

1. Iterate certificate URI SANs and match `spiffe://iboot.local/service/<name>` or `/client/<name>`;
2. Fall back to Subject CN when no match;
3. When neither is available, treat the caller as anonymous and return 403 on a matching rule.

The gateway, eight Servlet services, operations console and WebFlux gateway share the same resolver; filter
and policy signatures are unchanged.

### 24.3 Acceptance

```bash
mvn -pl iboot-service-authz test
bash scripts/regress/internal-tls.sh
bash scripts/regress/service-authz.sh
```

`service-authz.sh` uses the local CA to temporarily sign a certificate with "CN=iboot-file, SPIFFE
ID=iboot-gateway": access to `/api/user/**` should pass authorization as gateway (returning 401 awaiting
JWT), while a certificate with only CN is still denied with 403 as file.

### 24.4 Boundaries

- Host development starts SPIRE by default through `dev-init.sh` and fetches SVIDs for the ten services; full Compose mode fetches SVIDs through a per-service sidecar by default, and `IBOOT_SVID_ENABLED=false` is required to fall back to the local CA.
- SVID DNS SANs include the service name, `localhost` and `host.docker.internal`, compatible with host discovery, loopback health checks and Prometheus scraping.
- OPA is the centralized policy decision point; when `opa-url` is empty it still falls back to the local `ServiceAuthorizationPolicy`.
- No Kubernetes mesh is deployed; the Docker Compose L3 plane is registered as "SPIFFE identity + OPA policy + mTLS".
- Switching the trust domain requires changing both `tls-init.sh` and `ClientCertificateIdentity`; multiple trust domains are not supported yet.

## 25. Sentinel Dashboard TLS and Login (B5.11)

Sentinel Dashboard is the last observability console to converge: it was previously loopback HTTP with
login disabled locally. B5.11 brings it onto the same baseline as Grafana/Kibana.

### 25.1 HTTPS

- `tls-init.sh` adds `sentinel-dashboard` to the portal certificate SANs and generates `docker/certs/runtime/sentinel-keystore.p12` (alias `sentinel`, password `changeit`).
- The Dashboard enables HTTPS through Spring Boot properties:

```text
-Dserver.ssl.enabled=true
-Dserver.ssl.key-store=file:/certs/sentinel-keystore.p12
-Dserver.ssl.key-store-password=changeit
-Dserver.ssl.key-store-type=PKCS12
-Dserver.ssl.key-alias=sentinel
```

- The host entry is `https://localhost:8858`; clients inside Docker use `https://sentinel-dashboard:8858`.
- Health checks and `dev-init.sh` verify with the local CA and do not use `-k`.

### 25.2 Login

- Login is enabled both locally and in production (`auth.enabled=true`); the base compose defaults to `sentinel` / `sentinel123`.
- Overlaying `docker-compose.prod.yml` in production requires explicit `SENTINEL_DASHBOARD_USER` and `SENTINEL_DASHBOARD_PASSWORD`; compose fails directly when they are missing.
- The portal `sys.sentinel.dashboard.url` changes to HTTPS; console entries are unified as link cards, the `embed` configuration is removed, and pages open in a new tab.

### 25.3 Acceptance

```bash
scripts/tls-init.sh --check
bash scripts/regress/observability-tls.sh
```

You should see the Dashboard TLS handshake succeed, plaintext fail, missing CA fail, and anonymous access
to `/app/briefinfos.json` redirected or rejected.

### 25.4 Boundaries

- Dashboard's reverse-probe service command port 8719 remains HTTP, used only inside the Docker network and not published to the host.
- Rules are still delivered from Nacos; restarting the Dashboard does not affect running rate-limit rules.

## 26. RocketMQ Server Certificate Verification (B5.12)

Official `rocketmq-client-java:5.2.2` hard-codes `InsecureTrustManagerFactory.INSTANCE` in `RpcClientImpl`,
so TLS only encrypts and does not verify the server certificate; the latest release is still 5.2.2; B5.12
patches this limitation with a minimal compatibility layer.

### 26.1 Compatibility Layer

- workflow and notify each have a same-FQCN `org.apache.rocketmq.shaded...InsecureTrustManagerFactory` under `src/main/java`, exposing only the `INSTANCE` referenced by the client.
- The Spring Boot fat jar's `BOOT-INF/classes` takes precedence over `BOOT-INF/lib`, so the compatibility layer overrides the insecure implementation inside the client jar; the rest of the client logic is unchanged.
- gRPC's `ClientTlsHandler` already enables `HTTPS` hostname verification; the compatibility layer replaces only the trust manager and does not disable hostname verification.
- Initialization failure throws `ExceptionInInitializerError`, and the client fails closed rather than falling back to trusting all certificates.

### 26.2 Trust Store

- By default the JVM `javax.net.ssl.trustStore` is used; this project's host and container processes both point at `docker/certs/truststore.p12`.
- Optional overrides:

```text
-Diboot.rocketmq.trustStore=/path/truststore.p12
-Diboot.rocketmq.trustStorePassword=changeit
-Diboot.rocketmq.trustStoreType=PKCS12
```

Or the corresponding environment variables `IBOOT_ROCKETMQ_TRUSTSTORE`,
`IBOOT_ROCKETMQ_TRUSTSTORE_PASSWORD` and `IBOOT_ROCKETMQ_TRUSTSTORE_TYPE`.

### 26.3 SAN

Applications connect to `rocketmq-tls:8081`, so `tls-init.sh` adds `rocketmq-tls` to the portal certificate
SANs. `--check` verifies that SAN; old certificates require `scripts/tls-init.sh --force` or
`scripts/tls-rotate.sh --rotate --restart docker`.

### 26.4 Acceptance

```bash
scripts/tls-init.sh --check
bash scripts/regress/rocketmq-server-auth.sh
bash scripts/regress/rocketmq-acl.sh
```

`rocketmq-server-auth.sh` covers the SAN, fat-jar packaging, correct-CA delivery and failure with the wrong
CA (JDK cacerts); `rocketmq-acl.sh` continues to cover workflow publishing and notify consumption.

### 26.5 Boundaries and Upgrades

- The compatibility layer depends on the client's internal class path and is a temporary upstream patch; after upgrading `rocketmq-client-java`, first confirm `RpcClientImpl` no longer references the insecure trust manager, then delete both compatibility layers and related tests.
- RocketMQ is still not mTLS: clients have no certificate identity, and caller identity comes from the ACL access key.

## 27. OPA Centralized Service-to-Service Authorization (B5.14)

Servers still determine the caller from the client certificate first; B5.14 delegates path-level rule
evaluation to OPA to avoid policy implementation drift across services.

### 27.1 Decision Path

- With `IBOOT_SERVICE_AUTHORIZATION_OPA_URL=http://opa:8181` (host `http://localhost:8181`), `ServiceAuthorizationPolicy` submits `caller`, `path` and first-match-ordered rules to `POST /v1/data/iboot/authz/allow`.
- OPA returns `{"result":true|false}`; the gateway WebFlux filter uses an asynchronous call, and Servlet uses a synchronous wrapper.
- Connection failure, timeout (500ms by default), non-200 or a missing result all count as denial; when `opa-url` is empty it falls back to local rules.
- Rules still come from each service's configuration; OPA does not copy rules and only evaluates centrally.

### 27.2 Acceptance

```bash
scripts/regress/opa-authz.sh
scripts/regress/service-authz.sh
```

`opa-authz.sh` covers: OPA health, `opa test`, allow/deny, the portal/file-service path with OPA enabled,
and fail-closed 403 after OPA stops.

### 27.3 Boundaries

- OPA runs as two replicas locally in Compose, with `opa-lb` (nginx) for DNS discovery and passive failover; services connect to `http://opa-lb:8181`, so a single replica failure does not cause all denials.
- Clients retry connection failures/timeouts within bounds and optionally cache explicit decisions for 5s with bounded capacity (disabled by default); failures are not cached, and when all replicas are unavailable it still fails closed. Production should still set timeout/retry budgets for the deployment environment and run failure drills.
- No Kubernetes mesh is introduced; the Compose topology uses OPA + SPIFFE + mTLS as the policy/identity plane.

## 28. SPIRE Workload API and Service SVIDs (B5.14 / B6)

SPIRE is deployed with the `spire` profile. Since B6, `dev-init.sh` and `docker-deploy.sh` enable SVIDs by
default: host development retrieves them directly, and full Compose mode retrieves them through a one-off
per-service sidecar into a named volume. Setting `IBOOT_SVID_ENABLED=false` explicitly falls back to
mkcert.

### 28.1 Startup and Acceptance

```bash
scripts/spire-up.sh
bash scripts/regress/spire-svid.sh
scripts/spire-down.sh
```

- `spire-server` uses SQLite, a disk key manager, join-token node attestation and a local disk upstream CA.
- `spire-agent` completes node attestation with the join token and serves the Workload API at `/run/spire/sockets/agent.sock`.
- `spire-demo` registers with a Docker label selector, and the obtained SVID URI SAN is `spiffe://iboot.local/service/iboot-demo`.
- `spire-down.sh` deletes only the three SPIRE containers and keeps data volumes; it does not use `compose down`, avoiding impact on the main stack.

### 28.2 Host Service SVID Switch

`dev-init.sh` performs these steps by default:

1. Start SPIRE Server/Agent (`spire` profile) and register `iboot-svid-<service>` entries;
2. Retrieve the SVID with a Docker-label-selector workload container and write it under `docker/certs/svid/<service>/`;
3. Merge the SPIRE upstream CA into `docker/certs/ca/rootCA.pem`, rebuild trust stores and runtime copies;
4. Start services with `IBOOT_TLS_CERT_FILE=.../svid.0.pem` and `IBOOT_TLS_KEY_FILE=.../svid.0.key`;
5. Change host Nacos discovery addresses to `localhost` (SVIDs have no IP SAN, and all services are on the same host).

Operations entry:

```bash
scripts/spire-svid-sync.sh --status
scripts/spire-svid-sync.sh --refresh --restart host   # Re-fetch SVIDs and restart host services
bash scripts/regress/spire-svid-services.sh
```

- The SPIRE Server `ca_ttl` is 30 days, and service entries use `x509SVIDTTL` 30 days; scheduling refreshes before expiry. Manual entries: `scripts/spire-svid-sync.sh --check` (exit 1 below the threshold) and `--status` (`refresh_needed`).
- Periodic scheduling: `scripts/svid-refresh-schedule.sh --install --target=auto` checks daily at 04:00 by default and refreshes when remaining validity is below 7 days or the SVID is missing; host targets run `--refresh --restart host`, and Compose targets delegate to `docker-svid-refresh.sh`. Inspect status with `scripts/svid-refresh-schedule.sh --status`. Logs: `logs/svid-refresh.log`; metrics are written to `docker/certs/runtime/svid-refresh.prom` for Prometheus text-file collection.
- After entry changes the Agent caches the old SVID; `spire-svid-sync.sh --setup` restarts the Agent to clear the cache.
- Monitoring: the Prometheus `spire-health` job probes Server/Agent `/ready` with blackbox; `svid-alerts` covers control-plane unavailability, refresh failure/stagnation and SVID near-expiry. Metrics come from `docker/certs/runtime/svid-refresh.prom` (node-exporter text-file collection). Alertmanager routes `team="security"` to `security-webhook`. Acceptance uses `scripts/regress/spire-svid-monitor.sh`.
- Presigning/fetching still uses mkcert's Prometheus/blackbox client certificates; server SVIDs are verified by the trust bundle.

### 28.3 Full Compose Mode

`docker-deploy.sh` enables SVIDs by default: it loads the `docker/docker-compose.svid.yml` overlay and
`--profile spire --profile svid`. Each service has a one-off `svid-<service>` sidecar:

- It retrieves the SVID through the Agent Workload API and writes it into the named volume `svid_<service>`;
- The application container mounts `/svid` read-only, with `IBOOT_TLS_CERT_FILE`/`IBOOT_TLS_KEY_FILE` pointing at the SVID;
- The application `depends_on` the sidecar with `service_completed_successfully`;
- The private key is relaxed to 644 inside the volume so the app user can read it.

mkcert leaf rotation on the SVID stack does not require reverting to the base compose: `tls-rotate.sh
--restart docker|rolling` detects `docker-svid-*` containers and delegates to `docker-svid-refresh.sh`, and
services keep loading SVIDs.

Before SVID expiry (scheduled by `svid-refresh-schedule.sh` by default; the manual entries follow):

```bash
scripts/docker-svid-refresh.sh              # Re-fetch and rolling-restart the ten services
scripts/docker-svid-refresh.sh --no-restart # Only refresh the SVIDs in the volumes
```

`IBOOT_SVID_ENABLED=false` falls back to the mkcert certificate chain.

### 28.4 Boundaries

- SVIDs have no built-in hot reload; after refresh, services still need a restart to load new certificates, which the scheduling script wraps.
- Scheduling is the same as `tls-rotate-schedule.sh`: it does not write developer cron jobs by default; the first deployment must run `--install` on the target host. In multi-host scenarios use `tls-ca-orchestrate.sh --hosts ... --install-schedules --execute` to install host by host and `--status --execute` to inspect.
- No Kubernetes control plane or sidecar mesh is deployed.
- SPIRE's CA, tokens and data volumes are local development assets and are not committed; SVID private keys are written only to named volumes or `docker/certs/svid` (ignored).

## 29. Zero Trust Residual Boundary Inventory

The **single inventory** for the current phase is in
[docs/zh/28 Current Baseline and Exceptions](./28-tls-zero-trust-baseline.md): there are currently no incomplete
action items; the rest are accepted risks, upstream limitations or phase items and are not counted again
as outstanding work.

Chapter mapping in this guide:

- Seata has no native TLS/authentication → §19;
- SVID refresh and Compose restart paths → §18.5, §23.4, §28;
- Kubernetes sidecar mesh → §27.3, §28.4;
- Sentinel 8719 → §12.4, §25.4;
- Nacos HTTP token only → §13.1;
- SPIRE productionization, SVID IP SAN, multi-trust-domain probes → §28.4 and the exception registry in docs/28.

Rotation scheduling has been installed as a local systemd user timer; other hosts must run `--install`
separately, and status is inspected with `scripts/tls-rotate-schedule.sh --status`. CA rotation and Docker
rolling release are in §23.4; cross-host stage ordering and inspection are in the
`scripts/tls-ca-orchestrate.sh` part of §23.4 of this guide.
