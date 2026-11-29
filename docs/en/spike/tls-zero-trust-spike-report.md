# TLS and Zero Trust Spike Report (B0)

> Language: [English](./tls-zero-trust-spike-report.md) · [中文](../../zh/spike/tls-zero-trust-spike-report.md)

> **Date**: 2026-11-20
> **Positioning**: B0 preliminary verification for TLS and zero-trust delivery. It answers only "can it be done, and where are the traps"; it produces no production code.
> **Related change**: none. B0 is not an OpenSpec change; the first deliverable change `add-edge-tls` is created when B1 starts.
> **Environment**: Ubuntu 26.04 / JDK 25.0.3 / Node 22.23.1 / OpenSSL 3.5.5 / Docker 29.9.3 / mkcert 1.4.4 (all local).

## 1. Conclusion

**B0 gate passed (with conditions)**: L1 transport encryption is feasible locally, but the data plane must be
classified by component and cannot be estimated as "configure everything once".

| Component / capability | Conclusion | Key constraint |
|---|---|---|
| mkcert trust chain (curl / Node / Java / container) | **Go** | JDK uses a PKCS12 truststore; Node uses `NODE_EXTRA_CA_CERTS`; browser trust needs one sudo step |
| Vite HTTPS + HTTPS upstream + HMR WSS | **Go** | The upstream certificate must be trusted by Node; HMR uses `wss://` |
| MySQL 8.4 + Druid | **Go** | `sslMode=VERIFY_IDENTITY` + `require_secure_transport=ON` |
| Redis 8 + Lettuce | **Go** | `rediss://` + JDK truststore; plaintext rejected |
| Silo | **Go** | `--certs-dir` + `public.crt` / `private.key`; presigned URLs require browser CA trust |
| Nacos 3.3 HTTP + gRPC TLS | **Go (with conditions)** | Certificate paths must include `file:`; gRPC TLS must use `JAVA_TOOL_OPTIONS`, `JAVA_OPT_EXT` does not work |
| RocketMQ 5.5 Proxy TLS | **Go (encryption only)** | Clients do not verify certificates; the same port still accepts plaintext, TLS is not enforced |
| Seata 2.6 | **No-Go** | Neither client nor server has native transport TLS; only a front TCP TLS terminator or deferral |

## 2. Trust Chain

### 2.1 Local CA and Certificates

Use mkcert to generate a local CA and leaf certificate; leaf SANs cover:

```text
localhost, 127.0.0.1, ::1, host.docker.internal,
iboot.local, *.iboot.local,
iboot-system, iboot-gateway, iboot-auth,
mysql, redis, elasticsearch, nacos, seata-server, rocketmq-proxy
```

mkcert was built with `go install filippo.io/mkcert@v1.4.4`; apt also has
`mkcert 1.4.4-1ubuntu2`, but `sudo apt-get` on this machine requires terminal authentication and could not
be used directly.

`mkcert -install` failed when writing the system trust store:

```text
ERROR: failed to execute "tee": exit status 1
sudo: A terminal is required to authenticate
```

The CA itself was generated, and all non-browser trust chains passed; **browser trust installation is a
one-time privileged B1 step** that requires the user to run `! sudo mkcert -install` (or install the apt
package first).

### 2.2 Verification Results

| Client | With CA | Without CA |
|---|---|---|
| curl | `200 ok` | `unable to get local issuer certificate (20)` |
| Node | `200 ok` | `UNABLE_TO_VERIFY_LEAF_SIGNATURE` |
| Java 25 (`HttpClient`) | `200 ok` | `PKIX path building failed` |
| curl in container | `200 ok` | `unable to get local issuer certificate (20)` |

The Java truststore is built with:

```bash
keytool -importcert -noprompt -alias iboot-local-ca \
  -file rootCA.pem -keystore truststore.p12 \
  -storetype PKCS12 -storepass changeit
java -Djavax.net.ssl.trustStore=/path/truststore.p12 \
     -Djavax.net.ssl.trustStorePassword=changeit ...
```

### 2.3 Container-Related Constraints

- Docker file sharing does not allow mounting `/tmp`; `/home/lam/.cache` can be mounted. Certificate directories should be inside the repository (`.gitignore`) or the user directory, not `/tmp`.
- The runtime image `eclipse-temurin:25.0.5_8-jre` has **no curl / wget**. Application container health checks are currently TCP probes and are unaffected; middleware health checks use curl, and after TLS they must mount the CA and add `--cacert`, and must not bypass with `-k`.

## 3. Vite

Verified with a minimal Vite 5.4.21 project:

```ts
server: {
  https: { cert: fs.readFileSync('server.pem'), key: fs.readFileSync('server-key.pem') },
  proxy: {
    '/iboot/api': { target: 'https://localhost:8443', changeOrigin: true }
  }
}
```

After starting with `NODE_EXTRA_CA_CERTS=rootCA.pem`:

| Case | Result |
|---|---|
| `curl --cacert` page access | 200 |
| HTTPS upstream through the Vite proxy | `ok` |
| HMR WebSocket `wss://` (`vite-hmr`) | `WSS OPEN` |
| Access without CA | Certificate verification fails |

Conclusion: the Vite dev server, HTTPS upstream and HMR WSS all work; B1 only needs to add `server.https`
to `vite.config.ts` and switch the proxy target to HTTPS.

## 4. MySQL 8.4 + Druid

Server parameters:

```bash
--ssl-ca=/tls/rootCA.pem --ssl-cert=/tls/server.pem --ssl-key=/tls/server-key.pem \
--require_secure_transport=ON
```

Results:

| Case | Result |
|---|---|
| Server `SHOW STATUS LIKE 'Ssl_cipher'` | `TLS_AES_128_GCM_SHA256` |
| Client `--ssl-mode=VERIFY_IDENTITY --ssl-ca` | Succeeds |
| Client `--ssl-mode=DISABLED` | `ERROR 3159: Connections using insecure transport are prohibited` |
| Druid + Connector/J `sslMode=VERIFY_IDENTITY&requireSSL=true` | Connects, `cipher=TLS_AES_256_GCM_SHA384` |
| Druid + `sslMode=DISABLED` | Initialization fails for the same reason |

Conclusion: the database layer can land directly; B2 must connect the Druid URL, JVM truststore and
certificate mounts.

## 5. Redis 8 + Lettuce

Server parameters:

```bash
--port 0 --tls-port 16379 \
--tls-cert-file /tls/server.pem --tls-key-file /tls/server-key.pem \
--tls-ca-cert-file /tls/rootCA.pem --tls-auth-clients no
```

| Case | Result |
|---|---|
| `redis-cli --tls --cacert` | `PONG` |
| Plaintext `redis-cli` | `Server closed the connection` |
| Lettuce `rediss://` + JDK truststore | `PING=PONG` |
| Lettuce `redis://` | Connection fails |

Conclusion: Redis can land directly; B4 changes `--tls-auth-clients` to `yes` when client certificates
are required.

## 6. Silo

Silo keeps MinIO's certificate-directory contract: `public.crt` + `private.key`, started with
`--certs-dir /certs`.

| Case | Result |
|---|---|
| `https://.../minio/health/live` + CA | 200 |
| Plaintext HTTP | 400 (Silo rejects HTTP requests) |

Presigned URLs become `https://localhost:9000/...`, and the browser must trust the local CA; B2 must also
change `IBOOT_FILE_SILO_PUBLIC_ENDPOINT` and the health check (`mcli ready local` alias address).

## 7. Nacos 3.3

### 7.1 HTTP / Console

Enable Spring Boot's `server.ssl` through environment variables:

```text
SERVER_SSL_ENABLED=true
SERVER_SSL_KEY_STORE=file:/certs/keystore.p12
SERVER_SSL_KEY_STORE_PASSWORD=changeit
SERVER_SSL_KEY_STORE_TYPE=PKCS12
```

| Case | Result |
|---|---|
| API `https://...:8848/nacos/v1/ns/operator/metrics` + CA | 200 |
| Same address over HTTP | 400 |
| Console `https://...:8080/v3/console/health/readiness` + CA | 200 |

### 7.2 gRPC (9848)

Server configuration:

```text
nacos.remote.server.rpc.tls.enableTls=true
nacos.remote.server.rpc.tls.certChainFile=file:/certs/server.pem
nacos.remote.server.rpc.tls.certPrivateKey=file:/certs/server-key.pem
nacos.remote.server.rpc.tls.mutualAuthEnable=false
nacos.remote.server.rpc.tls.trustCollectionCertFile=file:/certs/rootCA.pem
```

Client configuration (Nacos client 3.1.1 connecting to 3.3.0 server):

```text
nacos.remote.client.rpc.tls.enable=true
nacos.remote.client.rpc.tls.trustCollectionChainPath=file:/path/rootCA.pem
nacos.remote.client.rpc.tls.trustAll=false
```

Results:

- `openssl s_client` to 9848: `TLSv1.3`, `Verify return code: 0`;
- The Nacos client starts with `status=UP` and `registerInstance` succeeds; `getAllInstances`' immediate result is affected by the client cache, so a reproduction may first see an empty list and succeed on a later query;
- `trustAll=false` works when the SAN is `localhost`; connecting through a container IP or a hostname not in the SAN fails.

### 7.3 Three Traps That Must Be Written into B2

1. **Certificate paths must include `file:`**. Without the prefix they are treated as classpath resources and fail with `class path resource [certs/server.pem] cannot be opened`. The same applies to server and client trust paths.
2. **`JAVA_OPT_EXT` cannot pass JVM properties**. The Nacos image appends `JAVA_OPT_EXT` after `-jar nacos-server.jar`, so `-D...` becomes an application argument and TLS does not take effect. Use `JAVA_TOOL_OPTIONS` or `application.properties`.
3. **gRPC port offset**. Clients connect to `serverAddr` port + 1000 (8848 → 9848); port mappings must preserve that offset, otherwise clients cannot connect.

Spring Cloud Alibaba end-to-end onboarding was not verified in B0: the client TLS properties are Nacos
client properties, not Spring properties, and must be injected through JVM/system properties; B2 must run
service registration/discovery separately once.

## 8. RocketMQ 5.5

Proxy configuration `rmq-proxy.json`:

```json
{
  "rocketMQClusterName": "DefaultCluster",
  "useEndpointPortFromRequest": true,
  "tlsTestModeEnable": false,
  "tlsKeyPath": "/certs/server-key.pem",
  "tlsCertPath": "/certs/server.pem"
}
```

Results:

| Case | Result |
|---|---|
| `openssl s_client` to gRPC 8081 | `TLSv1.3`, `Verify return code: 0` |
| Java client 5.2.2 `enableSsl(true)` sends a message | Succeeds |
| Same client `enableSsl(false)` sends a message | **Also succeeds** |

Two key limitations:

1. **TLS is not enforced**. The Proxy uses `ProxyAndTlsProtocolNegotiator` for protocol detection on the same port and accepts both plaintext and TLS. Enabling TLS means "available", not "TLS only".
2. **The client does not authenticate the server**. `RocketMQ client 5.2.2`'s `RpcClientImpl` uses `GrpcSslContexts.forClient()` in the SSL branch and then sets `InsecureTrustManagerFactory.INSTANCE`, without verifying the CA or hostname. It prevents passive eavesdropping but not man-in-the-middle.

Conclusion: the RocketMQ path cannot be included in the "zero-trust identity" narrative and can only be
labeled an **encrypted channel**. To enforce TLS, a front TCP proxy that accepts TLS only (nginx stream /
envoy) or network segmentation is required; client authentication is not available in this version.

## 9. Seata 2.6

Inspected server `seata-core-2.6.0.jar`, `seata-common-2.6.0.jar`, `seata-config-core-2.6.0.jar` and client
2.5.0-series jars:

- No TLS / SSL classes;
- No `tls` / `ssl` configuration keys;
- The default `application.yml` also has no transport TLS configuration.

Conclusion: **Seata 2.6.0 has no native transport TLS**. Options:

1. **Defer**, and state explicitly in the documentation and acceptance criteria that "the Seata path does not participate in this round of TLS" (recommended);
2. Put a TCP TLS terminator (stunnel / nginx stream) in front of 8091, with clients connecting to the terminator; the last hop from the terminator to Seata is still plaintext, so it is "partial encryption", not end to end.

Do not let Seata block B2; it should be an independent B5 item or an explicit exception.

## 10. Impact on Later Batches

### B1 Edge TLS

- Use a single 443 entry (`https://localhost`) to avoid a second issuer switch; gateway 8443 is internal/debug only.
- Before B1 starts, one privileged operation is needed to install the local CA into the system/browser trust store; otherwise the browser still warns.
- The CLI must support an HTTPS base URL and the JDK truststore; `bin/iboot` or the documentation must show `-Djavax.net.ssl.trustStore` usage.
- The regression scripts' `REG_BASE` / `REG_AUTH_BASE` / `REG_OIDC_REDIRECT` and all `curl` calls must support `IBOOT_SCHEME` and `--cacert`.

### B2 Service-to-Service and Core Data Plane

- MySQL / Redis / Silo / JWKS / gateway egress proceed per this report's conclusions.
- Nacos is feasible, but the three traps must be in the design: `file:` paths, `JAVA_TOOL_OPTIONS`, port offset; and a Spring Cloud Alibaba end-to-end verification must be added.
- Seata is removed from B2 scope.
- Gateway WebFlux to HTTPS upstream and Spring Boot SSL bundle assembly were not verified in B0; put them in B2's v0 mini-verification.

### B3 Log and Search Plane

- ES, Kafka, Logstash, Kibana and exporters were not covered this round and still need a separate spike; do not assume "a little configuration" because B0 passed.
- RocketMQ can enable TLS, but record it as "encryption only, no authentication, not enforced"; if acceptance requires plaintext to fail, an additional front TLS proxy is needed.

### B4 / B5 Identity and Convergence

- mTLS between Spring services remains doable; Nacos mTLS (`mutualAuthEnable=true`) can be verified in B4/B5.
- RocketMQ and Seata cannot participate in workload identity; mark them explicitly as exceptions in the zero-trust boundary diagram.

## 11. Unverified Items and Residual Risks

| Item | Status | Handling |
|---|---|---|
| ES 9 security + HTTPS, full Logstash / Kibana / exporter path | Not verified | Separate B3 spike |
| Kafka SSL listener, dual listeners, `KafkaAppender` | Not verified | Separate B3 spike |
| Neo4j `bolt+s://` | Not verified | Verify on demand in B2/B3 (`graph` profile) |
| Gateway WebFlux outbound HTTPS + truststore | Not verified | B2 minimal verification |
| nginx → gateway HTTPS upstream | Not verified | B1/B2 verify `proxy_ssl_trusted_certificate` |
| Spring Boot `spring.ssl.bundle.*` assembly in 8 services | Not verified | B2 unified verification |
| Nacos + Spring Cloud Alibaba end to end | Not verified | Must be added in B2 |
| Browser actually trusting the local CA | Not verified | Run `mkcert -install` at B1 start and accept in the browser |
| Certificate rotation / expiry regression | Not verified | Add "fail when remaining validity < 30 days" in B1 |
| macOS / Windows development machines | Not verified | Documentation states Linux is authoritative |

## 12. Reproduction and Cleanup

All verification was done in temporary directories and temporary containers and deleted afterwards:

- Temporary CA, leaf certificates, PKCS12 truststore and mkcert binary;
- MySQL / Redis / Silo / Nacos / RocketMQ temporary containers and custom networks;
- HTTPS stub and temporary Vite process.

The key reproduction commands are given in the sections above. Notes:

- `mkcert -install` and apt installation require terminal authentication; run them in the session with `! sudo ...`;
- Do not commit certificate private keys; do not put temporary verification directories in `/tmp` (Docker file sharing refuses the mount);
- The Docker VM may still retain memory after containers are destroyed; check resources before heavy load.

## 13. B0 Exit Conclusion

- **L1 edge TLS and service-to-service TLS: feasible**, proceed as B1 → B2.
- **Data plane classified by component**: MySQL / Redis / Silo directly; Nacos with three configuration constraints; RocketMQ encryption only; Seata deferred or fronted by a terminator.
- **"TLS enabled" is not "zero trust"**: the RocketMQ client does not authenticate the server, and Seata has no TLS; both must be explicit exceptions in the B4/B5 boundary diagram.
- B1's first task is not writing nginx, but getting the local CA trust chain and `tls-init.sh` idempotent generation working.
