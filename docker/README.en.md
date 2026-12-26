# iBoot Docker Full-Stack Deployment

> Language: [English](./README.en.md) · [中文](./README.md)

`docker-compose.yml` in this directory orchestrates all services; build and startup are wired together by
`scripts/docker-deploy.sh` at the repository root. The whole flow starts from a clean checkout and depends
only on Docker and image mirrors; no host-built jar or dist is required.

## Prerequisites

- Docker 24+, Docker Compose v2.20+
- Access to `swr.cn-north-4.myhuaweicloud.com` (base images)
- Access to `maven.aliyun.com` and `registry.npmmirror.com` (build dependencies)
- Root `.env` (template in `.env.example`) containing at least `DASHSCOPE_CHAT_API_KEY`
- **Memory**: 12GB+ available to Docker is recommended for the core stack; 16GB+ when observability components are included by default. The current environment is adjusted to 23.47GiB. Per-service heap: system/ai 1GB, others 512m.

## One-Command Startup

```bash
# Run from the repository root
scripts/docker-deploy.sh up
```

The command does the following in order:

1. Stop host processes started by `scripts/dev-init.sh` to avoid port and fat-jar conflicts;
2. Check and pull build/runtime base images;
3. Build the shared Maven builder image (the reactor is built only once);
4. Build all backend and frontend runtime images;
5. `docker compose up -d`, then the script polls health; one-off services such as `db-init` and `silo-init` count as complete on exit code 0;
6. Call `scripts/sentinel-init.sh --verify` to write Sentinel baseline rules to Nacos.

The first build downloads Maven and npm dependencies and usually takes 10–15 minutes; later builds use the
BuildKit cache mount and usually take 3–5 minutes.

## Common Commands

```bash
scripts/docker-deploy.sh up                  # Core + observability (default)
scripts/docker-deploy.sh up core             # Core components only
scripts/docker-deploy.sh up graph            # Core + Neo4j
scripts/docker-deploy.sh up full             # Core + observability + Neo4j
scripts/docker-deploy.sh status              # Show status
scripts/docker-deploy.sh logs iboot-system   # Show a service's logs
scripts/docker-deploy.sh down                # Stop and remove containers, keeping volumes
scripts/docker-deploy.sh purge --yes         # Remove containers and volumes (irreversible)
```


## Build Flow

```text
scripts/pull-docker-images.sh
        │  maven / node / temurin / nginx base images
        v
docker/Dockerfile.backend-builder
        │  mvn -B -DskipTests package (build all modules once)
        v
iboot-backend-builder:local
        │
        ├─ docker/Dockerfile.backend  (ARG MODULE=iboot-system)
        ├─ ... other backend modules
        └─ docker/Dockerfile.dbinit

iboot-portal/Dockerfile
        │  node:22-bookworm-slim builds dist
        v
nginx:1.30.6-alpine3.24
```

- Maven dependencies use the Alibaba Cloud mirror in `docker/maven/settings.xml` by default; CI passes `MAVEN_SETTINGS=docker/maven/settings-ci.xml` to use official Maven Central; these settings contain only public mirror addresses and no credentials. The host `/home/lam/repo/settings.xml` contains publishing credentials and must never be copied into an image.
- npm uses `https://registry.npmmirror.com` and does not depend on host `cnpm`.
- Runtime images contain only the JRE, the corresponding service jar and `script/run-java.sh`, without the Maven/JDK toolchain; all runtime images run as non-root UID/GID 999, and the portal container listens only on `8080`/`8443`.

## Native Experimental Image (C8)

`scripts/native-gateway.sh build` produces `iboot-gateway/target/iboot-gateway` and copies it to
`docker/native-gateway/` (already in `.gitignore`). The experimental image is not part of compose:

```bash
docker build -f docker/Dockerfile.gateway-native -t iboot-gateway-native .
docker run --rm -p 8088:8088 -v "$PWD/docker/certs:/certs:ro" iboot-gateway-native
```

The base image is the official Docker Hub `debian:bookworm-slim`, the process runs as UID 10001, and
the health check is a TCP probe. The image is only used for feasibility validation under the `local`
profile; see the [GraalVM Gateway Native Spike Report](../docs/en/spike/graalvm-gateway-spike-report.md).

## Services and Ports

In full Docker deployment, only the portal `80/443` binds all interfaces on the host; other published
container ports bind `127.0.0.1` only, for host development, debugging and regression. Unlisted internal
ports are not published. In host development mode, Java processes started directly by `dev-init.sh` listen
on `127.0.0.1` only; when native Docker cannot reach the host loopback, a relay bound only to the Docker
bridge gateway serves Prometheus/blackbox scraping.

| Service | Host port | Binding | Notes |
|---|---|---|---|
| iboot-portal | 80 / 443 | `0.0.0.0` | Frontend portal (nginx, container 8080/8443, non-root); 80 only redirects to HTTPS, the only public entry |
| iboot-gateway | 8088 | `127.0.0.1` | Unified gateway (HTTPS, internal address) |
| iboot-system | 8080 | `127.0.0.1` | System service |
| iboot-ai | 8081 | `127.0.0.1` | AI service |
| iboot-file | 8082 | `127.0.0.1` | File service |
| iboot-auth | 8083 | `127.0.0.1` | Auth service |
| iboot-notify | 8084 | `127.0.0.1` | Notification service |
| iboot-job | 8085 | `127.0.0.1` | Scheduling and backup |
| iboot-workflow | 8086 | `127.0.0.1` | Approval workflow |
| iboot-monitor | 8087 | `127.0.0.1` | Monitoring and log queries |
| iboot-ops | 8089 | `127.0.0.1` | Operations console (SBA) |
| sentinel-dashboard | 8858 | `127.0.0.1` | Sentinel governance console; HTTPS + login |
| opa-lb / opa ×2 | 8181 | `127.0.0.1` | Service-to-service authorization decisions; nginx load-balances two OPA replicas |
| seata-server | 8091 | `127.0.0.1` | Seata TC (AT global transactions); visible only to workflow/system on the `tx` network; the local image has no 7091 console |
| mysql | 3306 | `127.0.0.1` | MySQL 8.4 (TLS only) |
| redis | 6379 | `127.0.0.1` | Redis 8 (TLS ports only) |
| silo | 9000/9001 | `127.0.0.1` | Object storage and console (HTTPS) |
| elasticsearch | 9200 | `127.0.0.1` | Search (HTTPS + authentication) |
| kafka | 29092 | `127.0.0.1` | Host listener; containers use `kafka:9092`; all listeners use SSL |
| rocketmq-tls | 18081 | `127.0.0.1` | RocketMQ TLS-only entry; Proxy native ports are internal to the `mq` network; server certificate verification is in [docs/27 §26](<../docs/en/27-tls-zero-trust-guide.md>) |
| logstash | — | — | Not published; reads from Kafka and writes to Elasticsearch inside the orchestration network |
| nacos | 8848/9848/8849 | `127.0.0.1` | HTTPS API / gRPC TLS / console (8849) |
| tempo | 4317/4318/3200 | `127.0.0.1` | OTLP gRPC / OTLP HTTP / UI |

APM comparison profile (`apm`, not started by default, removable as a whole after the experiment):

| Service | Host port | Binding | Notes |
|---|---|---|---|
| skywalking-oap | 11800 / 12800 | `127.0.0.1` | gRPC reporting / GraphQL queries; admin port not published |
| skywalking-ui | 18082 | `127.0.0.1` | Horizon UI; default account is local-only |
| skywalking-banyandb | — | — | Not published; exactly matched to OAP 11.0.0 server API 0.11 |

> Business-service agents are not injected by compose: the current development path is host
> `scripts/dev-init.sh` adding `-javaagent` when `IBOOT_SKYWALKING_ENABLED=true`. How to mount agents in
> containers is left to phase 3.

Observability components (started by default; `up core` starts only the core):

| Service | Host port | Binding | Notes |
|---|---|---|---|
| prometheus | 9090 | `127.0.0.1` | HTTPS; scrape targets depend on the runtime mode, see below |
| grafana | 3000 | `127.0.0.1` | HTTPS dashboards |
| alertmanager | 9093 | `127.0.0.1` | HTTPS alerts |
| kibana | 5601 | `127.0.0.1` | HTTPS log search UI |
| thanos-query | 19192 | `127.0.0.1` | HTTPS query UI |
| thanos-sidecar / store / compact | — | — | Not published; Grafana reaches `thanos-query` over HTTPS on the `obs` network |
| mysql/redis/node/elasticsearch exporter | — | — | Not published; Prometheus scrapes inside the orchestration network |

> The five observability consoles provide HTTPS only and verify with the local CA; Sentinel Dashboard
> converged to HTTPS in B5.11 as well.

Graph database profile: Neo4j `7474` (HTTP) and `7687` (Bolt TLS), both bound to `127.0.0.1`.

SPIRE profile (`spire`): `spire-server` and `spire-agent` provide the Workload API; `spire-demo` lives in its own `spire-demo` profile and is registered and started by `scripts/spire-up.sh` to verify SVID;
`dev-init.sh` starts this profile by default and fetches SVIDs for the ten host services; full Compose mode
overlays `docker/docker-compose.svid.yml` with the `svid` profile, running a one-off certificate sidecar
per service and writing named volumes. `IBOOT_SVID_ENABLED=false` falls back to mkcert; SVID refresh is in
`scripts/docker-svid-refresh.sh`, and expiry checks and automatic refresh are scheduled by
`scripts/svid-refresh-schedule.sh` (daily at 04:00 by default; failures go to `logs/svid-refresh.log` and
Prometheus text metrics). Startup and acceptance are in `scripts/spire-up.sh`,
`scripts/spire-svid-sync.sh`, `scripts/regress/spire-svid-services.sh` and
`scripts/regress/compose-svid.sh`.

TLS rotation profile (`tls-rotate`, not started by default): the `tls-rotate` container checks certificates
daily and only re-signs on failure, restarting business containers through the Docker API; it does not write
host cron/systemd. The profile mounts the Docker socket and repository root and is for local/containerized
development only, started only after explicit maintainer approval. One-off verification uses
`TLS_ROTATE_RUN_ONCE=1`, see `scripts/regress/tls-rotate-scheduler.sh`.

Since B2, 8080–8089 provide HTTPS only; since B5.2 they also require client certificates. MySQL/Redis/
Silo/Neo4j accept TLS only; MySQL/Redis business clients must also present client certificates; Silo enables
`MINIO_IDENTITY_TLS_ENABLE=on`, and the file/AI services use per-service certificates to call
`AssumeRoleWithCertificate` for short-lived credentials; Nacos HTTP keeps the token exception. Since B3, ES,
Kafka and Logstash also accept TLS only; Nacos likewise accepts TLS only since B4.

### Network Segmentation

Compose defines six networks: `edge` / `app` / `data` / `obs` / `mq` / `tx`:

| Network | Members | Boundary |
|---|---|---|
| `edge` | portal, gateway, system service, operations console | single portal entry; the portal does not join the data-plane networks |
| `app` | gateway, system service, operations console, eight business services, Prometheus, `rocketmq-tls` | service-to-service calls, metrics scraping and the RocketMQ TLS entry |
| `data` | middleware (excluding Seata and the RocketMQ cluster), business and init jobs, Logstash/Kibana/Grafana/Thanos/exporters | business and data-plane communication |
| `mq` | RocketMQ NameServer/Broker/Proxy/init jobs, `rocketmq-tls` | RocketMQ cluster and the TLS front proxy only |
| `tx` | `seata-server`, `iboot-workflow`, `iboot-system` | transaction coordination and its two participants only |
| `obs` | Prometheus, Grafana, Alertmanager, Thanos, SkyWalking, exporters | observability component communication |

The portal container cannot resolve or connect to `mysql`, `redis`, `elasticsearch` or `nacos`; this is a
regress-verifiable boundary, not just a documentation convention. Exposure checks are in
[`scripts/regress/exposure.sh`](../scripts/regress/exposure.sh).

Prometheus has two configurations: full Docker deployment and direct `docker compose up` use
`prometheus.docker.yml` (service-name targets) by default; `dev-init.sh` overrides to `prometheus.yml`
(`host.docker.internal` targets) in host development mode. Both scrape service metrics over HTTPS with
`/certs/rootCA.pem`.

## Startup Order

```text
mysql (healthy)
  └─> db-init (exit 0)
        └─> iboot-system (healthy)
              ├─> other business services
              ├─> iboot-gateway (healthy) ──> iboot-portal
              └─> iboot-ops

redis / nacos ──> all backend services
silo ──> iboot-file / iboot-ai
elasticsearch ──> iboot-notify / iboot-monitor / iboot-ai
kafka ──> logstash ──> side channel, not a startup dependency; kafka-init creates iboot-logs once
sentinel-dashboard ──> side channel, rules delivered via Nacos; stopping the console does not affect business
```

- `db-init` has `restart: no`; on migration failure it exits non-zero and no backend service starts.
- Backend health checks use bash `/dev/tcp` port probing and do not depend on curl/wget in the image.
- Other services start only after `iboot-system` is healthy because they read configuration from the shared database at startup.
- Nacos stays resident in the core startup; service-to-service `@LoadBalanced` calls and SBA instance discovery depend on it.

## Environment Variables

- Application services read private configuration such as DashScope, mail, SMS, notification tokens and backup keys through `env_file: ../.env`.
- Compose `environment` overrides host addresses from `.env`, for example:
  - `MYSQL_HOST=mysql`, `REDIS_HOST=redis`, `NACOS_ADDR=nacos:8848`
  - `ELASTICSEARCH_URIS=https://elasticsearch:9200`, `ELASTICSEARCH_USERNAME`, `ELASTICSEARCH_PASSWORD`
  - `TEMPO_OTLP=https://tempo:4318/v1/traces`
  - `IBOOT_LOGGING_KAFKA_SECURITY_PROTOCOL=SASL_SSL`, `IBOOT_LOGGING_KAFKA_SASL_USERNAME=iboot_log`
  - `JWT_JWK_SET_URI=https://iboot-auth:8083/oauth2/jwks`
- The gateway uses `SPRING_PROFILES_ACTIVE=nacos`.
- The auth issuer and callbacks are `https://localhost`, `https://localhost/callback` and `https://localhost/login`; browsers use the portal on 443, and gateway `8088` is not a client entry.
- The portal build argument `IBOOT_PORTAL_OIDC_ISSUER` defaults to `https://localhost`; certificates are generated into `docker/certs/` by `scripts/tls-init.sh` and mounted read-only into the portal container.
- ES certificates must be mounted at `/usr/share/elasticsearch/config/certs` (a 9.5 entitlement restriction); Kafka keystore and password files go to `/etc/kafka/secrets`.
- Nacos mounts `./certs/runtime:/certs:ro` and uses `nacos-keystore.p12` for HTTPS; gRPC TLS and client certificates are enabled by `nacos.remote.*.rpc.tls.*` system properties in `JAVA_TOOL_OPTIONS`.
- `.env` must provide `ELASTIC_PASSWORD` and `KIBANA_SYSTEM_PASSWORD`; Kibana 9.5 cannot use the `elastic` superuser, and `elasticsearch-init` idempotently syncs the `kibana_system` password.
- Auth-service signing keys are written to the `auth_keys` volume via `IBOOT_AUTH_JWK_FILE=/app/keys/iboot-auth-jwk.json`. Do not delete that volume, otherwise all issued tokens become invalid after the auth service restarts.
- Local full stack disables operations-console authentication by default (`IBOOT_OPS_SECURITY_ENABLED=false`); production must enable it and inject `IBOOT_OPS_PASSWORD`.
- Local full stack enables Sentinel Dashboard login by default (`sentinel` / `sentinel123`); non-local environments must overlay `docker/docker-compose.prod.yml` and inject `SENTINEL_DASHBOARD_USER` / `SENTINEL_DASHBOARD_PASSWORD`.
- Docker deployment disables `iboot-job` backups by default (`IBOOT_BACKUP_ENABLED=false`), because the runtime image has no docker CLI and the backup self-check fails. When backups are needed, mount the Docker socket for that service and install the client separately; before that, the backup case in full Docker regression fails, a known deployment limitation.

### Object Storage and Silo

Full Docker deployment uses Silo by default (`IBOOT_FILE_STORAGE_TYPE=silo`). Compose fixes the in-container
`IBOOT_FILE_SILO_ENDPOINT` to `https://silo:9000` and the presigned address
`IBOOT_FILE_SILO_PUBLIC_ENDPOINT` to `https://localhost:9000`. Host development reads
`https://localhost:9000` from `sys_config`; for local disk, set `IBOOT_FILE_STORAGE_TYPE=local` in `.env`.

- After changing the storage type, restart `iboot-file`, `iboot-system` and `iboot-job`;
- Existing local files are not migrated to Silo automatically; export them first or switch the type back to `local`;
- `sys.silo.console.url` stays `http://localhost:9001` because it is a browser address;
- The monitoring service's Silo check actually connects only when the storage type is `silo`.

## Internal TLS and mTLS (B2 / B5.1 / B5.2 / B5.3)

- Business services and the gateway mount `truststore.p12`, `ca/rootCA.pem` and `services/` separately as read-only paths under `/certs` (not the whole `/certs` directory, because Docker cannot create single-file mountpoints such as `/certs/client.p12` under a read-only parent mount), and use `server.ssl` through `IBOOT_TLS_CERT_DIR=/certs`; each service then loads its own `services/<service>.pem` certificate through `IBOOT_TLS_CERT_FILE` / `IBOOT_TLS_KEY_FILE`. `JAVA_TOOL_OPTIONS` injects the PKCS12 truststore.
- Service ports set `server.ssl.client-auth=need` and accept only client certificates signed by the local CA; service certificate EKUs include both `serverAuth` and `clientAuth`.
- Portal nginx mounts `portal.pem` and uses `proxy_ssl_certificate` for upstream access; Prometheus and blackbox scrape service ports with dedicated certificates under `/certs/clients/`.
- The four exporters provide HTTPS + client certificates only; Prometheus scrapes with its own client certificate, configured in `scripts/exporters/`. Certificate rotation entry: `scripts/tls-rotate.sh`.
- Automatic scheduling: `scripts/tls-rotate-schedule.sh --install --restart=docker` installs a daily check that only re-signs and rebuilds currently running compose services on failure; `--status` / `--uninstall` manage it. Prefer a systemd user timer and fall back to the current user's crontab; see [docs/27 §23.2](../docs/en/27-tls-zero-trust-guide.md).
- RocketMQ uses the `mq` network + `rocketmq-tls` (nginx `stream` + `ssl_preread`) forwarding TLS only; Broker/Proxy enable ACL 2.0, workflow/notify each hold an access key, and the operations account is for initialization only; Seata uses the `tx` network, accessible only to workflow/system.
- Service-to-service requests are path-authorized by client certificate CN (`iboot-service-authz`); `IBOOT_SERVICE_AUTHORIZATION_ENABLED=true` is injected by the compose common environment; the matrix is in [docs/27 §20](<../docs/en/27-tls-zero-trust-guide.md>).
- MySQL starts with `--require_secure_transport=ON`, and service accounts are also bound to `REQUIRE SUBJECT`; Redis enables `tls-auth-clients yes`, and both business and exporter clients present certificates; Silo starts with `--certs-dir /certs`; Neo4j's `graph` profile enables Bolt TLS.
- Data-plane health checks use the local CA; ES/Kafka/Logstash/Nacos accept TLS only.
- `iboot-auth`, service-to-service and JWKS addresses are all `https://`; Nacos instances register with `secure=true`.
- Nacos gRPC client certificates use each service's own `services/iboot-<service>.pem` (mounted at `/certs/nacos-client.pem`) and no longer share `portal.pem`.
- Roll back with the previous image/compose; no runtime plaintext fallback is provided.

Certificate generation and negative cases are in
[docs/27](<../docs/en/27-tls-zero-trust-guide.md>) and
[`scripts/regress/internal-tls.sh`](../scripts/regress/internal-tls.sh).

## Middleware Accounts (B4.3 → B5.5)

| Component | Account | Purpose |
|---|---|---|
| MySQL | `root` | First bootstrap in the container loopback only; no network login |
| MySQL | `iboot_migrator` | `db-init` migration account, DDL/DML on the `iboot` database, no account management |
| MySQL | `iboot_provisioner` | Account and table-grant initialization, no global administration |
| MySQL | `iboot_<service>` | Each of the eight data services, DML on the `iboot` database, no DDL |
| MySQL | `iboot_exporter` | mysqld-exporter read-only |
| Redis | `iboot_<service>` | Each of the eight data services' ACL users; `default` is disabled |
| Redis | `iboot_exporter` | redis-exporter and health-check read-only monitoring commands |
| Silo | `iboot_file` / `iboot_job` | File service and backup jobs, `iboot-files` bucket only |
| Silo | `iboot_ai` | AI service, `iboot-ai` bucket only |
| Silo | root account | `silo-init`, Thanos and operations only |
| Nacos | `iboot_<service>` | Registration/configuration accounts for the ten services |
| Nacos | `iboot` | Management scripts; administrator `nacos` is used only by initialization scripts |
| Neo4j | `neo4j` | AI graph capability; `NEO4J_PASSWORD` is required, Compose fails when missing |
| Kafka | `iboot_log` | Log production for the ten deployable services, may only write `iboot-logs` |
| Kafka | `iboot_logstash` | Logstash consumption, may only read that topic and consumer group |
| Kafka | `iboot_tools` / `broker` | Initialization/operations and inter-broker communication, superusers |
| RocketMQ | `iboot_rocketmq` | Broker/Proxy initialization, `mqadmin` and troubleshooting only |
| RocketMQ | `iboot_workflow` | Only PUB on `iboot-notification` |
| RocketMQ | `iboot_notify` | Only SUB on that topic, its consumer group and retry topic |
| ES | `iboot_ai` / `iboot_notify` | Knowledge-base and content-index read/write, authorized by index prefix |
| ES | `iboot_monitor` / `iboot_grafana` | Log-index read-only |
| ES | `iboot_logstash` | Log-index writes |
| ES | `iboot_exporter` | Cluster and index read-only monitoring |
| ES | `elastic` | `es-users-init`, initialization and operations scripts only |

- `.env` must provide `MYSQL_<SERVICE>_PASSWORD` (eight data services), `REDIS_<SERVICE>_PASSWORD` (eight data services), `NACOS_<SERVICE>_PASSWORD` (ten services), `MYSQL_ROOT_PASSWORD`, `MYSQL_MIGRATOR_PASSWORD`, `MYSQL_PROVISIONER_PASSWORD`, `MYSQL_EXPORTER_PASSWORD`, `REDIS_EXPORTER_PASSWORD`, `KAFKA_BROKER_PASSWORD`, `KAFKA_LOG_PASSWORD`, `KAFKA_LOGSTASH_PASSWORD`, `KAFKA_TOOLS_PASSWORD`, `SILO_ROOT_USER/PASSWORD`, `SILO_FILE_*`, `SILO_JOB_*`, `SILO_AI_*`, `NACOS_USERNAME/PASSWORD`, `NACOS_ADMIN_PASSWORD`, `NACOS_AUTH_TOKEN`, `NEO4J_PASSWORD`, `ES_*_PASSWORD` and `GRAFANA_ADMIN_PASSWORD`.
- `mysql-users-init`, `nacos-init`, `silo-init` and `es-users-init` are one-off tasks; `db-init` depends on them before migrating and starting services.
- Business services receive only their own MySQL/Redis/Nacos and Silo credentials; `x-app-env` clears other services' and root credentials.
- MySQL write privileges are granted by the table-level matrix in `scripts/mysql-table-grants.tsv`, applied by `mysql-grants-init` after `db-init`; Redis named users restrict key/channel prefixes.
- Nacos clients must use `NACOS_SERVER_ADDR=https://nacos:8848`; `NACOS_ADDR` remains the `host:port` used by scripts.
- Grafana is anonymous read-only (Viewer), and the admin password comes from `GRAFANA_ADMIN_PASSWORD`; local Sentinel also enables login, and production must explicitly inject account credentials in `docker-compose.prod.yml`.
- Acceptance: `scripts/regress/middleware-auth.sh`, covering the per-service identity matrix (MySQL processlist, Redis `CLIENT LIST`, per-account Nacos login, Silo cross-bucket denial), process-environment isolation, Kafka missing-credential/unauthorized-topic cases and ES account boundaries.

## Sentinel Governance

- `sentinel-dashboard` runs on `8858`; login is enabled both locally and in production, with production overlaying `docker-compose.prod.yml` and explicitly injecting credentials; HTTPS only.
- `scripts/docker-deploy.sh up` writes Nacos baseline rules after health checks; manual verification:
  `bash scripts/sentinel-init.sh --verify`.
- Rule data-ids: `iboot-gateway-flow-rules`, `iboot-notify-flow-rules` (group `SENTINEL_GROUP`). Dashboard changes affect runtime memory only and revert to the baseline on restart or Nacos refresh.
- Full documentation is in [docs/23 §13](../docs/en/23-microservice-foundation-guide.md).

## Microservice Governance Consoles

The portal's "Microservice Governance" menu provides Nacos and Sentinel console entries.

- **Host Vite development**: the Nacos console has login disabled and is embedded in the portal; the Sentinel console has login enabled and opens in a new window; Nacos is reached through Vite's `/nacos-console` proxy.
- **Docker full stack**: the portal is served by nginx and does not proxy the Nacos console, so compose overrides the development defaults in `sys_config` with `SYS_NACOS_CONSOLE_URL=https://localhost:8849` and `SYS_NACOS_CONSOLE_EMBED=false`; the page shows an informational card and redirects to `https://localhost:8849`. Both values can be overridden in the root `.env` with same-named variables.
- **Non-local deployment**: keep console authentication, set `sys.nacos.console.embed` and `sys.sentinel.dashboard.embed` to `false` in the parameter configuration, and change the Nacos address to an intranet absolute address; production nginx must not add a `/nacos-console` proxy.

- In the development environment, Nacos is embedded through the portal same-origin proxy `/nacos-console/`; the Vite proxy forwards the console SPA and `/v3` API and strips `X-Frame-Options`; production nginx does not configure this proxy;
- `NACOS_AUTH_CONSOLE_ENABLE=false` is for local compose only and must not reach production;
- Sentinel also enables login locally, and production must explicitly inject credentials;
- Full documentation is in [docs/23 §8.6](../docs/en/23-microservice-foundation-guide.md).

## Volumes

| Volume | Purpose |
|---|---|
| `mysql_data` | MySQL data |
| `redis_data` | Redis data |
| `silo_data` | Object storage |
| `es_data` | Elasticsearch data |
| `prometheus_data` / `grafana_data` / `alertmanager_data` | Monitoring data |
| `thanos_store_data` / `thanos_compact_data` | Thanos long-term storage |
| `admin_logs` | All service logs (one file per application name) |
| `uploads_data` | Shared local upload directory for system / file / job |
| `auth_keys` | Auth-service RSA signing keys; old tokens remain verifiable after an auth-service restart |
| `neo4j_data` / `neo4j_logs` | Graph database |
| `tempo_data` | Distributed tracing |
| `skywalking_banyandb_data` | SkyWalking storage for the APM comparison experiment; deleted with the `apm` profile |

A normal `down` does not delete volumes; only `purge --yes` runs `down -v`.

## Portal Same-Origin Proxy

Portal nginx serves pages on container 8443 (host 443 maps to 8443) and reverse-proxies these paths to the gateway:

- `/oauth2/**`, `/.well-known/**`, `/login`, `/connect/**` → auth and OIDC;
- `/api/**` → gateway (used by the CLI; the portal itself still uses `/iboot/api`);
- `/iboot/api` → gateway;
- `/iboot/ai` → gateway `/api/ai/**` (knowledge base, agents, chat, SSE supported);
- `/druid` → the system service's Druid database monitoring;
- `/swagger-ui.html`, `/v3/api-docs`, `/webjars` and similar → the system service's Swagger UI;
- `/sba` → operations console.

When adding a backend same-origin path, the proxy must be added at the same time; otherwise the SPA fallback
returns `index.html` for JSON or iframe requests, appearing as `Unexpected token '<'` or a blank page.

Host port 80 only returns 301; container 8443 (host 443) loads `docker/certs/portal.pem` and `portal-key.pem`, and the health check
verifies `https://127.0.0.1:8443/` with `docker/certs/ca/rootCA.pem` without parameters that skip certificate verification. For
certificates and browser trust, see [docs/27](<../docs/en/27-tls-zero-trust-guide.md>).

AI agents are enabled by default (`IBOOT_AI_AGENT_ENABLED=true`); the initial agent list is empty, so create
one first under "AI Workbench → Agent Management".

## Troubleshooting

### The First Build Is Slow or Dependency Downloads Fail

- Confirm the container can reach `https://maven.aliyun.com` and `https://registry.npmmirror.com`.
- The build cache lives in BuildKit; do not rebuild immediately after `docker builder prune` clears it.
- If a mirror tag is missing, `docker compose build` falls back to Docker Hub and fails; run `scripts/pull-docker-images.sh` first and confirm the `library/` prefix matches the script.

### `db-init` Fails

```bash
docker compose -f docker/docker-compose.yml logs db-init
docker compose -f docker/docker-compose.yml ps mysql
```

Common causes: MySQL not yet healthy, `MYSQL_*` not matching the actual container, or the migration script
itself failing. When `db-init` does not exit 0, backend services do not start.

### A Service Stays Unhealthy

```bash
docker compose -f docker/docker-compose.yml ps
docker compose -f docker/docker-compose.yml logs iboot-system
```

Focus on: whether Nacos registration works, whether the JWK address points at `iboot-auth:8083`, and whether
the database connection is usable. Health checks use TCP port probing; if the port is open but business
returns 500, check application logs and `/actuator/health`.

### Portal 502 or Unreachable

Confirm `iboot-gateway` is healthy and `iboot-portal`'s nginx can resolve `iboot-gateway:8088`. The portal
starting after the gateway is guaranteed by `depends_on`. If HTTPS will not open, first confirm the three
files under `docker/certs/` are mounted and the portal container health check passes, then visit
`https://localhost`; the browser must trust the local CA.

### Port Already in Use

Host `scripts/dev-init.sh` and the full compose stack cannot run at the same time. Run
`scripts/dev-init.sh --stop` first, or use `scripts/docker-deploy.sh up` (which stops host processes first).

## Roll Back to Host Development Mode

```bash
scripts/docker-deploy.sh down
scripts/dev-init.sh
```

Data volumes are kept; `dev-init.sh` continues to use the same MySQL container and database. For a complete
cleanup, use `scripts/docker-deploy.sh purge --yes`.

## Differences from the Old Deployment

- The old deployment entry built only `iboot-system` and assumed `docker-compose` v1; `scripts/docker-deploy.sh` now handles all modules and compose v2 uniformly.
- The old 10 `iboot-*/Dockerfile` files are replaced by the shared `docker/Dockerfile.backend` template; `iboot-*/script/run-java.sh` remains unchanged.
- The old compose orchestrated only infrastructure, with applications started on the host; applications, the portal, Nacos and Tempo are now on the same network.
