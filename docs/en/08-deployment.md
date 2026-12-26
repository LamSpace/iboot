# 08 Deployment Guide

> Language: [English](./08-deployment.md) · [中文](../zh/08-部署指南.md)

## Table of Contents

1. [Deployment Overview](#deployment-overview)
2. [DDD Architecture Deployment](#82-ddd-architecture-deployment)
3. [Environment Configuration](#environment-configuration)
4. [Local Development Deployment](#local-development-deployment)
5. [Docker Containerized Deployment](#docker-containerized-deployment)
6. [Production Deployment](#production-deployment)
7. [CI/CD Deployment](#cicd-deployment)
8. [Monitoring and Maintenance](#monitoring-and-maintenance)
9. [Troubleshooting](#troubleshooting)

## Deployment Overview

### 8.1 Overall Architecture

```text
User / CLI
   │ HTTPS
   ▼
iboot-portal (nginx container 8443 → host 443 / Vite 5173, the only public entry)
   │ /iboot/api
   ▼
iboot-gateway :8088 (routing, CORS, rate limiting, SSE passthrough)
   │ Nacos service discovery
   ▼
Eight business services :8080-:8087
  system · ai · file · auth · notify · job · workflow · monitor
   │
   ├── iboot-ops :8089 (side-channel operations console)
   └── Data and infrastructure
        MySQL · Redis · Elasticsearch · Silo · Nacos · RocketMQ
        Kafka · Seata · OPA · SPIRE · Tempo · Prometheus/Grafana · ELK
```

> The eight business services, the gateway and the operations console are deployed independently; the
> AI service has been an independent deployment unit since phase 1. The complete container, network,
> volume and startup order are defined by [`docker/README.md`](../../docker/README.en.md).

### 8.2 DDD Architecture Deployment

#### 8.2.1 DDD Layers and Deployment Mapping

Each business service is an independent container and still follows the four DDD layers internally; the
gateway and operations console have no business domain and do not use the four layers.

```text
iboot-portal container ── /iboot/api ──► iboot-gateway container :8088
                                          │ Nacos service discovery
        ┌─────────────┬───────────────┼───────────────┬─────────────┐
        ▼             ▼               ▼               ▼             ▼
  iboot-system   iboot-ai       iboot-file       iboot-auth    iboot-notify
  iboot-job      iboot-workflow iboot-monitor    iboot-ops
        │
        ▼
  Inside each service container: interfaces → application → domain → infrastructure
  Shared infrastructure: MySQL / Redis / Elasticsearch / Silo / Nacos / RocketMQ / Kafka / Seata
```

#### 8.2.2 Layer Deployment Configuration

**Interfaces Layer deployment:**
- Controller classes need no special configuration; Spring Boot scans them automatically
- Ensure `@RestController` and `@RequestMapping` annotations are correct
- Swagger documentation can be disabled in production

**Application Layer deployment:**
- Application services use the `@Service` annotation
- Transaction boundaries are defined in the application layer (`@Transactional`)
- Ensure the domain event publisher is configured correctly

**Domain Layer deployment:**
- The domain layer is plain Java code and needs no special deployment configuration
- Ensure domain models, value objects and repository interfaces are defined correctly
- Domain event listeners use `@EventListener`

**Infrastructure Layer deployment:**
- Repository implementations use the `@Repository` annotation
- MyBatis Mappers use `@Mapper` or XML configuration
- Ensure data source, Redis and Silo connections are configured correctly

### 8.3 Deployment Environment Requirements

| Environment | CPU | Memory | Disk | OS |
|------|-----|------|------|----------|
| Development | 4 cores | 16GB | 50GB | Linux/Windows/Mac |
| Testing | 8 cores | 32GB | 100GB | Linux |
| Production | 8 cores + | 32GB+ | 200GB+ | Linux |

> After the split this is N×JVM plus long-running middleware. 16GB is a comfortable development
> machine; when debugging only one service it can drop to 8GB, but observability and the log pipeline
> must then be disabled as needed. The complete trimming switches are in
> [ROADMAP §11](../../ROADMAP.md) (Chinese).

### 8.4 Software Dependencies

| Software | Version | Purpose |
|------|------|------|
| JDK | 25 | Backend runtime; the Spring Boot 4.0.3 baseline is JDK 17+, and the project uses 25 |
| Node.js | 20 LTS | Frontend build |
| MySQL | 8.4 | Data storage |
| Redis | 8.x | Cache and session storage |
| Neo4j | 5.26.33-community | Knowledge graph (optional, `graph` profile) |
| Nginx | 1.20+ | Reverse proxy |
| Docker | 20.10+ | Containerized deployment |
| Maven | 3.9+ | Project build |

## Environment Configuration

### 8.4 Backend Configuration File

**Complete application.yml configuration:**

```yaml
server:
  port: 8080
  servlet:
    context-path: /

spring:
  application:
    name: iboot-system

  # Data source configuration: only TLS by default; the account is per-service
  datasource:
    url: jdbc:mysql://${MYSQL_HOST:localhost}:${MYSQL_PORT:3306}/iboot?${MYSQL_SSL_PARAMS:sslMode=VERIFY_IDENTITY&requireSSL=true&serverTimezone=UTC&characterEncoding=utf8}
    username: ${MYSQL_USERNAME:iboot_system}
    password: ${MYSQL_PASSWORD}
    driver-class-name: com.mysql.cj.jdbc.Driver
    type: com.alibaba.druid.pool.DruidDataSource

  # Redis configuration: ACL account + TLS
  data:
    redis:
      host: ${REDIS_HOST:localhost}
      port: ${REDIS_PORT:6379}
      username: ${REDIS_USERNAME:iboot_system}
      password: ${REDIS_PASSWORD}
      ssl:
        enabled: ${REDIS_SSL_ENABLED:true}
      database: ${REDIS_DATABASE:0}
      timeout: 5000ms

  # Migrations are executed centrally by iboot-db-init; services do not run Flyway
  flyway:
    enabled: false

  # File upload configuration
  servlet:
    multipart:
      max-file-size: 50MB
      max-request-size: 100MB

# MyBatis configuration
mybatis:
  mapper-locations: classpath*:/mapper/**/*.xml
  type-aliases-package: com.iboot.system.infrastructure.persistence.po
  configuration:
    map-underscore-to-camel-case: true
    cache-enabled: false

# Authentication: OAuth2/OIDC access tokens are issued by iboot-auth; resource servers verify with the JWK public key
# Access tokens last 30 minutes; public clients receive no refresh token, and a 401 means the session is invalid
jwt:
  legacy-enabled: false      # Legacy symmetric-token compatibility disabled
  session-timeout: 30        # Redis session sliding expiration (minutes)

# Logging configuration
logging:
  level:
    root: INFO
    com.iboot.system: DEBUG
  pattern:
    console: '%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{50} - %msg%n'
    file: '%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{50} - %msg%n'
  file:
    name: logs/iboot-system.log
    max-size: 100MB
    max-history: 30

# Actuator monitoring configuration
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
  endpoint:
    health:
      show-details: always
  metrics:
    export:
      prometheus:
        enabled: true
```

### 8.5 Frontend Configuration File

**.env.production production configuration:**

```
# Production API base path
VITE_API_BASE_URL=/api

# Whether to enable sourcemaps
VITE_SOURCE_MAP=false

# Application title
VITE_APP_TITLE=iBoot Admin

# Version number
VITE_APP_VERSION=1.0.0
```

**vite.config.ts production build configuration:**

```typescript
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { resolve } from 'path'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': resolve(__dirname, 'src')
    }
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'https://localhost:8088',  // Requires a client certificate; see docs/zh/05
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, '/api')
      }
    }
  },
  build: {
    outDir: 'dist',
    minify: 'terser',
    terserOptions: {
      compress: {
        drop_console: true,
        drop_debugger: true
      }
    },
    rollupOptions: {
      output: {
        manualChunks: {
          'vue-vendor': ['vue', 'vue-router', 'pinia'],
          'element-plus': ['element-plus'],
          'echarts': ['echarts']
        }
      }
    }
  }
})
```

### 8.6 Environment Variables

| Variable | Description | Default |
|--------|------|--------|
| MYSQL_HOST / MYSQL_PORT | MySQL host and port | localhost / 3306 |
| MYSQL_USERNAME / MYSQL_PASSWORD | Per-service MySQL account for the current service (for example `iboot_system`) | none; startup fails when missing |
| MYSQL_SSL_PARAMS | JDBC TLS parameters | `sslMode=VERIFY_IDENTITY&requireSSL=true&...` |
| REDIS_HOST / REDIS_PORT | Redis host and port | localhost / 6379 |
| REDIS_USERNAME / REDIS_PASSWORD | Redis ACL account for the current service | `iboot_<service>`; password required |
| REDIS_SSL_ENABLED | Redis TLS switch | true |
| REDIS_DATABASE | Redis database | 0 |
| JWT_SECRET | Legacy symmetric-token compatibility key; the OAuth2 main path does not need it | Built-in development value; used only in legacy mode |
| IBOOT_AUTH_ACCESS_TOKEN_MINUTES | OAuth2 access token validity (minutes) | 30 |
| IBOOT_AUTH_REFRESH_TOKEN_MINUTES | OAuth2 refresh token validity (minutes) | 30; not issued to public clients |
| IBOOT_SERVICE_AUTHORIZATION_OPA_URL | OPA decision address; empty falls back to local rules | `http://localhost:8181` on the host, `http://opa:8181` in containers |
| IBOOT_SERVICE_AUTHORIZATION_OPA_TIMEOUT | OPA request timeout | 500ms |
| IBOOT_BACKUP_ENABLED | Whether to enable data backup | false |
| IBOOT_BACKUP_ENCRYPTION_KEY | AES-256-GCM master key (Base64 32 bytes, required when enabled) | empty |
| IBOOT_BACKUP_DOCKER_CONTAINER | MySQL container name used for mysqldump | iboot-mysql |
| IBOOT_BACKUP_DATABASE | Backup source database name | iboot |
| IBOOT_BACKUP_RESTORE_SCHEMA | Fixed drill database name | iboot_restore_drill |
| IBOOT_BACKUP_STALE_MINUTES | Timeout threshold for resetting running records (minutes) | 30 |

Since B5.5, middleware identities are split per service; the following variables must be injected from
the root `.env` or a secret manager, and startup fails when they are missing:

| Variable | Purpose |
|--------|------|
| `MYSQL_<SERVICE>_PASSWORD` | Per-service MySQL password for the eight data services (for example `MYSQL_SYSTEM_PASSWORD`) |
| `REDIS_<SERVICE>_PASSWORD` | Per-service Redis ACL password for the eight data services (for example `REDIS_SYSTEM_PASSWORD`) |
| `NACOS_<SERVICE>_PASSWORD` | Per-service Nacos password for the ten services (including `NACOS_GATEWAY_PASSWORD` and `NACOS_OPS_PASSWORD`) |
| `MYSQL_ROOT_PASSWORD` | Used only for the first bootstrap inside the MySQL container loopback; cannot log in from the Compose network or host |
| `MYSQL_MIGRATOR_PASSWORD` | Dedicated migration account password for `iboot-db-init`; not injected into business services |
| `MYSQL_PROVISIONER_PASSWORD` | Administrative account password for account and table-level grant initialization; not injected into business services |
| `MYSQL_EXPORTER_USER` / `MYSQL_EXPORTER_PASSWORD` | mysqld-exporter read-only account (default `iboot_exporter`) |
| `REDIS_EXPORTER_PASSWORD` | Read-only monitoring password for the Redis exporter and health checks |
| `KAFKA_BROKER_PASSWORD` | Kafka inter-broker SASL account password |
| `KAFKA_LOG_PASSWORD` | Log-producing account password for business services |
| `KAFKA_LOGSTASH_PASSWORD` | Logstash consuming account password |
| `KAFKA_TOOLS_PASSWORD` | Kafka initialization and operations superuser password |
| `ROCKETMQ_ADMIN_ACCESS_KEY` / `ROCKETMQ_ADMIN_SECRET_KEY` | RocketMQ operations account, for initialization and troubleshooting only |
| `ROCKETMQ_WORKFLOW_ACCESS_KEY` / `ROCKETMQ_WORKFLOW_SECRET_KEY` | workflow producer account |
| `ROCKETMQ_NOTIFY_ACCESS_KEY` / `ROCKETMQ_NOTIFY_SECRET_KEY` | notify consumer account |
| `SILO_ROOT_USER` / `SILO_ROOT_PASSWORD` | Silo root credentials, for initialization, Thanos and operations only |
| `SILO_FILE_ACCESS_KEY` / `SILO_FILE_SECRET_KEY` | File-service bucket-level account |
| `SILO_JOB_ACCESS_KEY` / `SILO_JOB_SECRET_KEY` | Backup-job bucket-level account |
| `SILO_AI_ACCESS_KEY` / `SILO_AI_SECRET_KEY` | AI-service bucket-level account |
| `NACOS_SERVER_ADDR` | Nacos client address; must include `https://` |
| `NACOS_USERNAME` / `NACOS_PASSWORD` | Nacos operations account, used only by management scripts |
| `NACOS_ADMIN_PASSWORD` | Nacos built-in administrator password, used only by initialization scripts |
| `NACOS_AUTH_TOKEN` | Nacos authentication token (Base64) |
| `NEO4J_PASSWORD` | Neo4j service account password; Compose fails when missing |
| `ES_AI_PASSWORD` / `ES_NOTIFY_PASSWORD` | Dedicated accounts for the knowledge-base and notification content indexes |
| `ES_MONITOR_PASSWORD` / `ES_GRAFANA_PASSWORD` | Read-only log accounts |
| `ES_LOGSTASH_PASSWORD` / `ES_EXPORTER_PASSWORD` | Log-writing and metrics-export accounts |
| `GRAFANA_ADMIN_PASSWORD` | Grafana administrator password; anonymous access is read-only |

> Data backup reuses `mysqldump 8.4` inside the `iboot-mysql` container through `docker exec` by
> default, so the application process must be able to run `docker`; no MySQL client is needed on the
> host. Complete steps are in [21 Data Backup and Restore Guide](./21-backup-restore-guide.md).

## Local Development Deployment

### 8.7 Backend Startup Steps

```bash
# Recommended: start middleware, Sentinel Dashboard/rules, db-init, eight business services, gateway and operations console
scripts/dev-init.sh

# Debug only the system service
mvn -pl iboot-system spring-boot:run
```

`dev-init.sh` handles multi-service dependencies and health checks; when starting only the system
service, downstream services such as auth and notify being unavailable is expected. The centralized log
pipeline (Kafka → Logstash → Elasticsearch) is started separately on demand; see
[docs/zh/11 §11.11.1](./11-observability.md). The container inventory and ports are defined by
[docker/README](../../docker/README.en.md).

### 8.7.1 AI Service Startup

The AI service is an independent process (8081) and requires Redis, MySQL (shared `iboot` database),
Elasticsearch, Silo and `iboot-system` to be running.

```bash
# The database, per-service accounts, table-level grants and Silo buckets are all prepared by dev-init.sh;
# confirm the middleware is ready before starting AI separately:
scripts/dev-init.sh --status

# Start (MYSQL_AI_PASSWORD, REDIS_AI_PASSWORD, NACOS_AI_PASSWORD and SILO_AI_* in .env must be filled in)
set -a; source .env; set +a
mvn -pl iboot-ai spring-boot:run \
  -Dspring-boot.run.jvmArguments="-Djavax.net.ssl.trustStore=docker/certs/truststore.p12 -Djavax.net.ssl.trustStorePassword=changeit"
```

`DASHSCOPE_CHAT_API_KEY`, `DASHSCOPE_EMBEDDING_API_KEY`, `DASHSCOPE_BASE_URL`, the MySQL/Elasticsearch/
Silo settings and `IBOOT_AI_RAG_ENABLED` must be injected; the OAuth2 main path verifies with the
`iboot-auth` JWK public key and no longer needs a shared `JWT_SECRET`. OCR is disabled by default and
requires `DASHSCOPE_OCR_API_KEY` when enabled. Full-stack Docker deployment already includes `iboot-ai`;
complete configuration and troubleshooting are in [22 AI Workbench Guide](./22-ai-workbench-guide.md).

### 8.8 Frontend Startup Steps

```bash
# 1. Enter the frontend directory
cd iboot-portal

# 2. Install dependencies
cnpm install
# Or use cnpm
ccnpm install

# 3. Start the development server
cnpm run dev

# Visit https://localhost:5173
```

### 8.9 Local Database Initialization

The `iboot` database and all table structures are created by `iboot-db-init`, and `scripts/dev-init.sh`
runs it automatically. To run it manually:

```bash
set -a; source .env; set +a
MYSQL_HOST=localhost MYSQL_PORT=3306 MYSQL_USERNAME=iboot_migrator \
  MYSQL_PASSWORD="$MYSQL_MIGRATOR_PASSWORD" MYSQL_TLS_ENABLED=true \
  java -Djavax.net.ssl.trustStore=docker/certs/truststore.p12 \
       -Djavax.net.ssl.trustStorePassword=changeit \
       -jar iboot-db-init/target/iboot-db-init-1.0.0-exec.jar
```

After manual execution, account and table-level grant initialization must also run; both connect as
`iboot_provisioner` inside containers, and `dev-init.sh` performs these two steps automatically:

```bash
docker compose -f docker/docker-compose.yml run --rm --no-deps mysql-users-init
docker compose -f docker/docker-compose.yml run --rm --no-deps mysql-grants-init
```

Business services no longer run Flyway (`spring.flyway.enabled=false`); migration scripts are
centralized in `iboot-db-init/src/main/resources/db/migration/`.

## Docker Containerized Deployment

### 8.10 Docker Compose Configuration

Full-stack orchestration is defined by `docker/docker-compose.yml`; the service inventory, ports,
volumes, startup order and troubleshooting are in [`docker/README.md`](../../docker/README.en.md). This
guide does not copy the entire Compose file, to avoid drift from the implementation.

The portal publishes only 80 (HTTPS redirect) and 443 externally; certificates are generated into
`docker/certs/` by `scripts/tls-init.sh` and mounted read-only by compose. The Docker public origin is
fixed to `https://localhost`, and the portal build argument `IBOOT_PORTAL_OIDC_ISSUER` defaults to the
same value. For certificates, trust and troubleshooting, see
[27 TLS and Zero Trust Guide](<./27-tls-zero-trust-guide.md>).

Since B2, business services and the gateway `8080–8089` provide HTTPS only; MySQL, Redis, Silo and Neo4j
(`graph` profile) accept TLS only, with certificates mounted read-only from `docker/certs/runtime/`.
MySQL service accounts are also bound to `REQUIRE SUBJECT '/CN=iboot-<service>'`, Redis enables
`tls-auth-clients yes` and business clients must present their own client certificates; Silo and Nacos
HTTP keep the explicit exception of server TLS plus account/token. Since B3, Elasticsearch, Kafka and
Logstash also accept TLS only; since B4, Nacos HTTP and gRPC accept TLS only, and Nacos gRPC also
requires client certificates (mTLS), with each service presenting its own
`services/iboot-<service>.pem`. Since B5.2, the HTTPS ports on `8080–8089` also require client
certificates; since B5.3, RocketMQ publishes only the `18081` TLS entry, and Seata allows only
`workflow`/`system` through the `tx` network; since B5.4, service-to-service requests are authorized by
path using the certificate identity, and since B5.8 the SPIFFE ID in the certificate URI SAN is
preferred (falling back to CN), enabled by `IBOOT_SERVICE_AUTHORIZATION_ENABLED=true`; since B5.6,
RocketMQ Broker/Proxy enables ACL 2.0 with separate access keys for workflow and notify; since B5.7, the
four exporters accept HTTPS + client certificates only, with rotation handled by
`scripts/tls-rotate.sh`; since B5.11, Sentinel Dashboard uses HTTPS + login; since B5.12, RocketMQ
clients verify the server certificate; since B5.13, MySQL permissions are tightened to table level and
Redis to key level; B5.14 optionally enables centralized OPA decisions and the SPIRE Workload API
(`spire` profile). Since B6, the host and Compose use SPIRE SVIDs as service mTLS certificates by
default (`IBOOT_SVID_ENABLED=false` falls back to mkcert), with expiry refresh scheduled by
`scripts/svid-refresh-schedule.sh`. Services, the gateway, portal nginx and Prometheus/blackbox each
mount and present their own certificate; direct `curl` requires `--cacert`, `--cert` and `--key`
together. The root `.env` must provide `ELASTIC_PASSWORD`, `ES_*_PASSWORD` and
`KIBANA_SYSTEM_PASSWORD`; the ES certificate mount point is
`/usr/share/elasticsearch/config/certs`, and the Kafka keystore and password files are mounted at
`/etc/kafka/secrets`. Business services use dedicated accounts created by `es-users-init`, and the
`elastic` superuser password is explicitly cleared in business containers.

`sentinel-dashboard` (8858) is a required governance component. The local compose **enables login by
default** (default `sentinel` / `sentinel123`); non-local environments must overlay
`docker/docker-compose.prod.yml` and inject explicit non-empty `SENTINEL_DASHBOARD_USER` /
`SENTINEL_DASHBOARD_PASSWORD`, otherwise compose fails directly. `docker-deploy.sh up` calls
`scripts/sentinel-init.sh` after services are healthy to write Nacos baseline rules; for manual
verification use `bash scripts/sentinel-init.sh --verify`.

#### Host Port Exposure

In a full Docker deployment, only the portal `80/443` binds `0.0.0.0` on the host; all other published
container ports bind `127.0.0.1` for host development, debugging and regression. The complete list is in
[`docker/README.md`](../../docker/README.en.md). In host development mode, Java processes started
directly by `dev-init.sh` are outside the container publishing surface.

| Category | Host ports | Binding |
|---|---|---|
| Portal | 80 / 443 | `0.0.0.0` |
| Gateway and business services | 8080–8089 | `127.0.0.1` |
| Data plane | 3306, 6379, 9000/9001, 9200, 8848/9848/8849, 8091, 29092, 18081 (RocketMQ TLS) | `127.0.0.1` |
| Governance and observability UIs | 8858, 9090, 3000, 9093, 5601, 19192, 18082, 3200 | `127.0.0.1`; all HTTPS except Sentinel |
| Graph database (`graph` profile) | 7474, 7687 | `127.0.0.1` |
| Logstash, Thanos, exporters, SkyWalking Banyandb/OAP admin | not published | — |

Docker port publishing bypasses common host firewalls, so "publish first, restrict later" does not work.
For acceptance, use `ss -ltn` or `scripts/regress/exposure.sh`: no `0.0.0.0` binding should appear other
than ports 80/443 for the portal.

#### Container Network Segmentation

Compose defines four networks: `edge` / `app` / `data` / `obs`. The portal joins only `edge`, so it cannot
resolve or connect to `mysql`, `redis`, `elasticsearch` or `nacos`; business services join `app` and
`data`; observability components join `obs` and `data` according to scraping and storage relationships.
The member table and boundaries are in the "Network Segmentation" section of
[`docker/README.md`](../../docker/README.en.md).

### 8.11 Backend Dockerfile

The backend uses the shared template `docker/Dockerfile.backend`: BuildKit first completes a Maven
reactor build through `docker/Dockerfile.backend-builder`, and the runtime image contains only the JRE,
module jars and `script/run-java.sh`. Module-level `iboot-*/Dockerfile` files no longer exist.

### 8.11.1 Native Experimental Image (C8)

`docker/Dockerfile.gateway-native` is the experimental image for the gateway native binary. It is not
part of the default Compose/Helm:

```bash
scripts/native-gateway.sh build
docker build -f docker/Dockerfile.gateway-native -t iboot-gateway-native .
docker run --rm -p 8088:8088 -v "$PWD/docker/certs:/certs:ro" iboot-gateway-native
```

The base image is the official Docker Hub `debian:bookworm-slim` (glibc 2.36), and the process runs as
UID 10001; the health check is a TCP probe. Certificate private keys must be readable by the container
user. See the [GraalVM Gateway Native Spike Report](<./spike/graalvm-gateway-spike-report.md>) for
experimental data.

### 8.12 Frontend Dockerfile

The frontend uses `iboot-portal/Dockerfile`: `node:22-bookworm-slim` builds `dist`, which is then copied
into an nginx runtime image. The runtime image runs as non-root UID/GID 999 and the container listens only
on `8080`/`8443`. The build stage accepts `VITE_OIDC_ISSUER` (default `https://localhost`), and process
environment variables take precedence over `.env` in the build context.

### 8.13 Frontend Nginx Configuration

The production configuration is defined by `iboot-portal/nginx.conf`: container port 8443 serves pages,
OIDC and `/api`, while 8080 only returns 301; Compose and the Kubernetes Service map host/Ingress 80/443 to
container 8080/8443 respectively; OIDC (`/oauth2/**`, `/.well-known/**`, `/login`, `/connect/**`) and `/api`
proxy to `iboot-gateway:8088`, preserving the original Host and `X-Forwarded-Proto`. Same-origin portal
paths such as `/iboot/api`, `/iboot/ai`, `/console/{service}/druid/index.html` (Druid),
`/swagger-ui/index.html` (aggregated docs) and `/sba` are used by console entries in new tabs, and
nginx presents the portal client certificate uniformly. `/console` proxies to the gateway, which routes
by service name and strips the two path segments. Console entries no longer use iframes; Nacos/Sentinel
and similar open absolute addresses directly, while Druid/Swagger/SBA use the same-origin paths above.
When adding a backend same-origin path, the proxy must be added at the same time; otherwise the SPA
fallback returns `index.html` for JSON requests.

Certificates are mounted at `/etc/nginx/certs/portal.pem` and `portal-key.pem`; health checks use
`/certs/rootCA.pem` to verify HTTPS (against `https://127.0.0.1:8443/`) and do not use parameters that skip
certificate verification.

### 8.14 Docker Deployment Steps

```bash
scripts/docker-deploy.sh up          # Generate certificates, build and start (core + observability by default)
scripts/docker-deploy.sh status
scripts/docker-deploy.sh logs iboot-system
scripts/docker-deploy.sh down
```

`mkcert` must be installed on the host before the first deployment; the script calls
`scripts/tls-init.sh` before startup and fails before starting containers when certificates are missing.
After startup, visit `https://localhost`; the browser must trust the local CA on first use
(`CAROOT=docker/certs/ca mkcert -install`).

The first build downloads Maven and npm dependencies and usually takes 10–15 minutes; later builds use
the BuildKit cache and usually take 3–5 minutes.

## Production Deployment

### 8.15 Nginx Production Configuration

```nginx
upstream gateway {
    least_conn;
    server 192.168.1.100:8088 weight=3;
    server 192.168.1.101:8088 weight=2;
    server 192.168.1.102:8088 weight=1;
    keepalive 32;
}

server {
    listen 80;
    server_name your-domain.com;

    # Redirect HTTP to HTTPS
    return 301 https://$server_name$request_uri;
}

server {
    listen 443 ssl http2;
    server_name your-domain.com;

    # SSL certificate configuration
    ssl_certificate /etc/nginx/ssl/your-domain.crt;
    ssl_certificate_key /etc/nginx/ssl/your-domain.key;
    ssl_protocols TLSv1.2 TLSv1.3;
    ssl_ciphers HIGH:!aNULL:!MD5;
    ssl_prefer_server_ciphers on;

    # Frontend static files
    location / {
        root /var/www/iboot-portal;
        index index.html;
        try_files $uri $uri/ /index.html;

        # Browser caching
        location ~* \.(jpg|jpeg|png|gif|ico|css|js|svg|woff|woff2|ttf|eot)$ {
            expires 1y;
            add_header Cache-Control "public, immutable";
        }
    }

    # API reverse proxy: always through the gateway; SSE needs a long connection timeout
    location /iboot/api {
        proxy_pass http://gateway;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection 'upgrade';
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_cache_bypass $http_upgrade;
        proxy_connect_timeout 60s;
        proxy_send_timeout 60s;
        proxy_read_timeout 3600s;   # SSE long connection
        proxy_buffering off;
    }

    # Access logs
    access_log /var/log/nginx/iboot-access.log;
    error_log /var/log/nginx/iboot-error.log;

    # Enable Gzip
    gzip on;
    gzip_vary on;
    gzip_min_length 1024;
    gzip_proxied any;
    gzip_comp_level 6;
    gzip_types text/plain text/css text/xml text/javascript application/json application/javascript application/xml+rss application/rss+xml font/truetype font/opentype application/vnd.ms-fontobject image/svg+xml;
}
```

### 8.16 Production Environment Optimization

**JVM startup parameters:**

```bash
JAVA_OPTS="-server \
-Xms4g \
-Xmx4g \
-Xmn2g \
-XX:MetaspaceSize=256m \
-XX:MaxMetaspaceSize=512m \
-XX:+UseG1GC \
-XX:MaxGCPauseMillis=200 \
-XX:+HeapDumpOnOutOfMemoryError \
-XX:HeapDumpPath=/var/log/iboot/heapdump.hprof \
-XX:+PrintGCDetails \
-XX:+PrintGCDateStamps \
-Xloggc:/var/log/iboot/gc.log"
```

**System parameter tuning (/etc/security/limits.conf):**

```
# File descriptor limits
* soft nofile 65536
* hard nofile 65536

# Process limits
* soft nproc 65536
* hard nproc 65536
```

### 8.17 Production Deployment Steps

Production must start **the eight business services, the gateway and the operations console**; it is not
enough to start only the `iboot-system` jar.

```bash
# 1. Build the entire reactor (do not build only iboot-system)
mvn -DskipTests clean package

# 2. Build the frontend
cd iboot-portal
cnpm install
cnpm run build

# 3. Recommended: reuse the same images and Compose orchestration
scripts/docker-deploy.sh up
```

Without containers, start the eight business services, the gateway and the operations console in
dependency order, injecting each service's own database, Redis and Nacos credentials; the startup order
and health checks are in [`docker/README.md`](../../docker/README.en.md). The Kubernetes/Helm roadmap is in
[ROADMAP §5 Cloud Native](../../ROADMAP.md) (Chinese); the local Kind and Helm full-stack baseline (C2/C3, all
business services with the portal as sole entry) and local CPU HPA/PDB/resource tuning (C6 local) are covered in
[33 Local Kind and Helm Deployment](./33-local-kind-helm-deployment.md), while production ACK remains on the
later roadmap.

## CI/CD Deployment

### 8.18 GitHub Actions Configuration

The repository's CI includes `.github/workflows/regress.yml`: the PR stage runs route coverage, the
build, contract and gateway tests, and a scheduled job runs the full-stack regression;
`.github/workflows/docs-i18n.yml` runs the bilingual documentation check; `.github/workflows/images-helm.yml`
runs `helm lint` and `helmfile template` render assertions on PRs touching images or manifests, and builds the
shared builder, all backend runtime images and the portal image while verifying non-root execution. Builds always
go through `scripts/build.sh`, images use the shared `docker/Dockerfile.backend` template, and no pipeline builds a
single module only.

### 8.19 Jenkins Pipeline

If Jenkins is used, organize it into these stages:

```groovy
stage('Build')  { steps { sh 'scripts/build.sh' } }
stage('Image')  { steps { sh 'scripts/docker-deploy.sh up' } }
stage('Verify') { steps { sh 'scripts/regress/regress.sh' } }
```

The image build argument is `--build-arg MODULE=<module>`; do not reference the removed module-level
`iboot-*/Dockerfile` in pipelines.

## Monitoring and Maintenance

### 8.20 Prometheus Configuration

Prometheus has two configurations, selected by `IBOOT_PROMETHEUS_CONFIG`:

- `prometheus.docker.yml`: the default, for direct `docker compose up` and `docker-deploy.sh`; targets are service names such as `iboot-system:8080`.
- `prometheus.yml`: host development mode, with targets `host.docker.internal:8080–8089`; `dev-init.sh` overrides it to this value before starting observability components.

**prometheus.yml (application metrics excerpt):**

```yaml
global:
  scrape_interval: 15s
  evaluation_interval: 15s

scrape_configs:
  # Service ports provide HTTPS only; scraping verifies with the local CA. Docker mode replaces targets with service names.
  - job_name: 'iboot-system'
    metrics_path: '/actuator/prometheus'
    scheme: https
    tls_config:
      ca_file: /certs/rootCA.pem
    static_configs:
      - targets: ['host.docker.internal:8080']

  - job_name: 'iboot-ai'
    metrics_path: '/actuator/prometheus'
    scheme: https
    tls_config:
      ca_file: /certs/rootCA.pem
    static_configs:
      - targets: ['host.docker.internal:8081']

  # iboot-file / auth / notify / job / workflow / monitor / gateway / ops
  # correspond to 8082 / 8083 / 8084 / 8085 / 8086 / 8087 / 8088 / 8089, configured the same way.

  - job_name: 'prometheus'
    scheme: https
    tls_config:
      ca_file: /certs/rootCA.pem
    static_configs:
      - targets: ['localhost:9090']

  - job_name: 'mysql-exporter'
    static_configs:
      - targets: ['mysql-exporter:9104']

  - job_name: 'redis-exporter'
    static_configs:
      - targets: ['redis-exporter:9121']
```

The Prometheus container mounts `docker/certs/runtime` to `/certs` and keeps
`extra_hosts: host.docker.internal:host-gateway` (already configured in compose). The complete 10
application jobs, exporters and alert rules are in `docker/scripts/prometheus/`; module onboarding steps
are in [11 Observability §11.16.1](./11-observability.md).

### 8.21 Health Check Endpoints

```bash
# Service ports require mTLS: include the local CA and the service client certificate
CURL="curl --cacert docker/certs/ca/rootCA.pem --cert docker/certs/services/system.pem --key docker/certs/services/system-key.pem"

# Check application health
$CURL https://localhost:8080/actuator/health

# Check the database connection
$CURL https://localhost:8080/actuator/health/db

# Check the Redis connection
$CURL https://localhost:8080/actuator/health/redis

# View system information
$CURL https://localhost:8080/actuator/info

# View monitoring metrics
$CURL https://localhost:8080/actuator/metrics
```

### 8.22 Log Management

**Log rotation configuration (logback-spring.xml):**

```xml
<configuration>
    <appender name="FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>logs/iboot-system.log</file>
        <rollingPolicy class="ch.qos.logback.core.rolling.TimeBasedRollingPolicy">
            <fileNamePattern>logs/iboot-system.%d{yyyy-MM-dd}.log</fileNamePattern>
            <maxHistory>30</maxHistory>
            <totalSizeCap>10GB</totalSizeCap>
        </rollingPolicy>
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{50} - %msg%n</pattern>
        </encoder>
    </appender>

    <root level="INFO">
        <appender-ref ref="FILE" />
        <appender-ref ref="CONSOLE" />
    </root>
</configuration>
```

### 8.23 Backup Strategy

**Database backup (manual troubleshooting script):**

> Business backups are executed by the `iboot-job` backup feature (see
> [21 Data Backup and Restore Guide](./21-backup-restore-guide.md)). The manual script below is only for
> troubleshooting; it must use the `iboot_job` service account and client certificate, **never root**.

```bash
#!/bin/bash

BACKUP_DIR="/backup/mysql"
DATE=$(date +%Y%m%d_%H%M%S)
DB_NAME="iboot"
DB_USER="iboot_job"
export MYSQL_PWD="$MYSQL_JOB_PASSWORD"

mkdir -p "$BACKUP_DIR"

mysqldump --ssl-mode=VERIFY_IDENTITY \
  --ssl-ca=docker/certs/ca/rootCA.pem \
  --ssl-cert=docker/certs/services/iboot-job.pem \
  --ssl-key=docker/certs/services/iboot-job-key.pem \
  -h127.0.0.1 -u"$DB_USER" "$DB_NAME" > "$BACKUP_DIR/iboot_$DATE.sql"

gzip "$BACKUP_DIR/iboot_$DATE.sql"

# Delete backups older than 30 days
find $BACKUP_DIR -name "iboot_*.sql.gz" -mtime +30 -delete

echo "Backup completed: iboot_$DATE.sql.gz"
```

**Scheduled jobs (crontab):**

```bash
# Back up the database every day at 2 AM
0 2 * * * /opt/scripts/backup-db.sh

# Clean up logs every Sunday
0 3 * * 0 /opt/scripts/cleanup-logs.sh
```

## Troubleshooting

### 8.24 Startup Problems

**Problem 1: Port already in use**

```
Error: Port 8080 was already in use.
```

**Solution:**
```bash
# Find the process using the port
lsof -i :8080
netstat -tlnp | grep 8080

# Kill the process
kill -9 <PID>

# Or change the configuration
server.port=8081
```

**Problem 2: Database connection failure**

```
com.mysql.cj.jdbc.exceptions.CommunicationsException: Communications link failure
```

**Solution:**
1. Check whether MySQL is running
2. Check the database connection configuration
3. Check the firewall settings
4. Check database user permissions

### 8.25 Performance Problems

**Problem: Slow application startup**

**Solution:**
```bash
# Increase the JVM heap
JAVA_OPTS="-Xms2g -Xmx4g"

# Druid connection pool
spring.datasource.druid.max-active=20
spring.datasource.druid.min-idle=5
```

### 8.26 Docker Problems

**Problem: Container fails to start**

```
Error starting container: address already in use
```

**Solution:**
```bash
# Check port usage
docker compose -f docker/docker-compose.yml ps
netstat -tlnp

# Stop the conflicting service
docker compose -f docker/docker-compose.yml down

# Change the port mapping
# Edit docker/docker-compose.yml and change the port to an unused one
```

## Related Documentation

### 8.27 Further Reading

- **[11 Observability](./11-observability.md)** - Monitoring and operations deployment, including Prometheus, Grafana and ELK guides
- **[10 Backend Configuration](./10-backend-configuration.md)** - Backend configuration details, including environment-specific settings
- **[23 Microservice Foundation Guide](./23-microservice-foundation-guide.md)** - Service inventory, ports, Nacos, gateway and least privilege
- **[27 TLS and Zero Trust Guide](<./27-tls-zero-trust-guide.md>)** - Certificates, SVIDs and pre-launch TLS checks
- **[docker/README.md](../../docker/README.en.md)** - Compose service inventory, volumes, startup order and troubleshooting
- **[ROADMAP §5 Cloud Native](../../ROADMAP.md)** - Helm, ACK, HPA, GitOps and GraalVM Native roadmap (Chinese)
