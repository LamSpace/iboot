# 05 Quick Start

> Language: [English](./05-quick-start.md) · [中文](../zh/05-快速开始.md)

## Table of Contents

1. [Environment Prerequisites](#environment-prerequisites)
2. [Backend Startup](#backend-startup)
3. [Starting the AI Service](#581-starting-the-ai-service)
4. [Frontend Startup](#frontend-startup)
5. [Database Initialization](#database-initialization)
6. [Docker Deployment](#docker-deployment)
7. [Troubleshooting](#troubleshooting)

## Environment Prerequisites

### 5.1 System Requirements

| Component | Minimum version | Recommended version | Notes |
|------|----------|----------|------|
| JDK | 25 | 25 | The project is compiled and run with Java 25 (the Spring Boot 4.0.3 baseline is JDK 17+) |
| Node.js | 18 | 20 LTS | Frontend build |
| MySQL | 8.4 | 8.4+ | Data storage |
| Redis | 8.x | 8.x | Cache and session storage |
| Maven | 3.8 | 3.9+ | Project build |
| Docker | 20.10 | 24.0+ | Containerized deployment |

### 5.2 Development Tools

| Tool | Purpose | Download link |
|------|------|----------|
| IntelliJ IDEA | Java IDE | https://www.jetbrains.com/idea/ |
| VS Code | Frontend editor | https://code.visualstudio.com/ |
| MySQL Workbench | Database management | https://www.mysql.com/products/workbench/ |
| Redis Desktop Manager | Redis GUI | https://redisdesktop.com/ |
| Postman | API debugging | https://www.postman.com/ |
| Navicat | Database management | https://www.navicat.com/ |

### 5.3 Environment Checks

**JDK check:**
```bash
java -version
# The output should contain "version "25"" or a newer version
```

**Node.js check:**
```bash
node -v
npm -v
# The output should contain "v20.x.x" or a newer version
```

**Maven check:**
```bash
mvn -version
# The output should contain "Maven 3.9.x" or a newer version
```

**MySQL check:**
```bash
mysql -V
# The output should contain "Ver 8.4" or a newer version
```

**Redis check:**
```bash
redis-cli --version
# The output should contain "redis-cli 8.x.x"
```

## Backend Startup

### 5.4 Clone the Project

```bash
git clone <repository-url>
cd iboot
```

Subsequent commands run from the repository root by default; multi-service startup is handled by
`scripts/dev-init.sh`.

### 5.5 Prepare Configuration and Secrets

Copy the configuration template and fill in the local secrets:

```bash
cp .env.example .env
```

At minimum, fill in:

| Variable | Purpose |
|---|---|
| `DASHSCOPE_CHAT_API_KEY` / `DASHSCOPE_EMBEDDING_API_KEY` | AI workbench chat and embeddings; `iboot-ai` refuses to start when they are missing |
| `MYSQL_ROOT_PASSWORD` | Used only for the first bootstrap inside the MySQL container loopback; no longer used to log in from the Compose network or the host |
| `MYSQL_MIGRATOR_PASSWORD` / `MYSQL_PROVISIONER_PASSWORD` | Migration and account-provisioning passwords for `iboot-db-init`; neither is injected into business services |
| `MYSQL_<SERVICE>_PASSWORD` | Per-service MySQL password for the eight data services |
| `REDIS_<SERVICE>_PASSWORD` | Per-service Redis ACL password for the eight data services |
| `NACOS_<SERVICE>_PASSWORD` | Per-service Nacos password for the ten services (including gateway/ops) |
| `SILO_ROOT_PASSWORD` / `SILO_*_SECRET_KEY` | Silo root account and per-service bucket accounts |
| `JWT_SECRET` | Legacy symmetric-token compatibility field; the OAuth2 main path does not need it |

The full variable table is in [08 Deployment Guide §8.6](./08-deployment.md) and the root
`.env.example`. `.env` is already in `.gitignore`; do not commit it.

### 5.6 Database and TLS Initialization

The `iboot` database, all table schemas, per-service MySQL accounts with table-level grants, and
Redis ACLs are all created by initialization scripts. **No manual database creation is needed, and no
module configuration file needs editing** (each service only has `application.yml`):

- `scripts/dev-init.sh` invokes `iboot-db-init` to create the database and tables, then runs
  `mysql-users-init` and `mysql-grants-init` to create accounts and tighten them to table-level
  privileges.
- The first startup automatically invokes `scripts/tls-init.sh` to generate the local CA, service
  certificates and the Java trust store. Browser trust requires a separate one-time
  `CAROOT=docker/certs/ca mkcert -install`.
- Business services no longer ship Flyway (`spring.flyway.enabled=false`) and do not accept plaintext
  database connections: JDBC defaults to `MYSQL_SSL_PARAMS=sslMode=VERIFY_IDENTITY&requireSSL=true&...`.

Production likewise injects connection parameters only through environment variables and keeps no
credentials in the repository:

```yaml
spring:
  datasource:
    druid:
      url: jdbc:mysql://${MYSQL_HOST}:${MYSQL_PORT:3306}/iboot?${MYSQL_SSL_PARAMS:sslMode=VERIFY_IDENTITY&requireSSL=true}
      username: ${MYSQL_USERNAME}
      password: ${MYSQL_PASSWORD}
  data:
    redis:
      host: ${REDIS_HOST}
      username: ${REDIS_USERNAME}
      password: ${REDIS_PASSWORD}
      ssl:
        enabled: true
```

### 5.7 Database Migration

Database creation and all migrations are executed centrally by `iboot-db-init`; service processes no
longer run migrations.

**Migration script location:**

```
iboot-db-init/src/main/resources/db/migration/
├── V1__baseline.sql            # Single-database schema and seed data
└── V2__... ~ V*.sql            # Incremental migrations
```

**Manual execution (using the migration account password and TLS trust store from `.env`):**

```bash
set -a; source .env; set +a
mvn -pl iboot-db-init -am package
MYSQL_HOST=localhost MYSQL_PORT=3306 MYSQL_USERNAME=iboot_migrator \
  MYSQL_PASSWORD="$MYSQL_MIGRATOR_PASSWORD" MYSQL_TLS_ENABLED=true \
  java -Djavax.net.ssl.trustStore=docker/certs/truststore.p12 \
       -Djavax.net.ssl.trustStorePassword=changeit \
       -jar iboot-db-init/target/iboot-db-init-1.0.0-exec.jar
```

### 5.8 Start the Backend

**Recommended: one-command startup**
```bash
scripts/dev-init.sh
```

The script starts middleware, the centralized log pipeline (Kafka/Logstash), the observability platform
(Prometheus/Grafana/Kibana/Alertmanager/Thanos) and Sentinel Dashboard, writes baseline rules, builds
as needed, runs `iboot-db-init`, starts the eight business services, the gateway and the operations
console in order, and waits for health. TLS is enabled by default: the script invokes
`scripts/tls-init.sh` to generate the local CA and certificates; browser trust requires a separate
one-time `CAROOT=docker/certs/ca mkcert -install`. From B2, service ports, portal-to-gateway,
service-to-service, JWKS and MySQL/Redis/Silo also use TLS; from B3, ES/Kafka/Logstash only use TLS;
from B4, Nacos HTTP and gRPC also accept TLS only. See [docs/zh/27](<./27-tls-zero-trust-guide.md>) for
internal TLS troubleshooting and rollback. After logging in to the portal, open the Nacos and Sentinel
consoles from the "Microservice Governance" menu; the portal opens entry cards in a new tab, showing
login credentials during development and only the account and password source in production. On an
intranet or mirror environment, append `-s <settings.xml>` after `mvn`; `dev-init.sh` prefers
`$MAVEN_SETTINGS`, and when it is unset automatically uses `$HOME/repo/settings.xml` if present.

The centralized log pipeline is enabled by default, and the runtime log page depends on it. Under
resource pressure, set `IBOOT_LOGGING_KAFKA_ENABLED=false` in `.env` to disable delivery, or set
`IBOOT_OBSERVABILITY_ENABLED=false` to skip the observability platform. Manual enablement details are
in [docs/zh/11 §11.11.1](./11-observability.md).

**Start a single service (debugging)**
```bash
set -a; source .env; set +a
mvn -pl iboot-system spring-boot:run \
  -Dspring-boot.run.jvmArguments="-Djavax.net.ssl.trustStore=docker/certs/truststore.p12 -Djavax.net.ssl.trustStorePassword=changeit"
```

**Run the JAR**
```bash
mvn -pl iboot-system -am package -DskipTests
java -jar iboot-system/target/iboot-system-1.0.0.jar
```

**Start from IDEA**
The main class is `com.iboot.system.IBootSystemApplication`; for multi-service debugging, prefer
`dev-init.sh` to avoid other services being unreachable when only the system service is running.

### 5.8.1 Starting the AI Service

The AI workbench is an independent service (8081). It requires Redis, MySQL (shared `iboot` database),
Elasticsearch, Silo and `iboot-system` to be running.

1. Configure the Bailian and knowledge-base variables in the root `.env`:

```ini
DASHSCOPE_CHAT_API_KEY=sk-...
DASHSCOPE_EMBEDDING_API_KEY=sk-...
DASHSCOPE_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode

MYSQL_HOST=localhost
MYSQL_PORT=3306
MYSQL_USERNAME=iboot_ai
MYSQL_PASSWORD=<same as MYSQL_AI_PASSWORD>
REDIS_PASSWORD=<same as REDIS_AI_PASSWORD>
NACOS_PASSWORD=<same as NACOS_AI_PASSWORD>
IBOOT_AI_MYSQL_DATABASE=iboot
ELASTICSEARCH_URIS=https://localhost:9200
ELASTICSEARCH_USERNAME=elastic
ELASTICSEARCH_PASSWORD=iboot-dev-elastic
ELASTIC_PASSWORD=iboot-dev-elastic
IBOOT_AI_SILO_ENDPOINT=https://localhost:9000
IBOOT_AI_SILO_ACCESS_KEY=iboot_ai
IBOOT_AI_SILO_SECRET_KEY=<same as SILO_AI_SECRET_KEY>
IBOOT_AI_SILO_BUCKET=iboot-ai
IBOOT_AI_RAG_ENABLED=true
```

2. Create the Silo `iboot-ai` bucket (commands are in [22 AI Workbench Guide](./22-ai-workbench-guide.md)).

3. Start the service:

```bash
set -a; source .env; set +a
mvn -pl iboot-ai spring-boot:run
```

4. Verify:

```bash
curl --cacert docker/certs/ca/rootCA.pem \
     --cert docker/certs/services/ai.pem --key docker/certs/services/ai-key.pem \
     https://localhost:8081/actuator/health
```

After logging in to the frontend, open "AI Workbench → Smart Chat" or "Knowledge Base". Menus and
permissions are maintained centrally by the `iboot-db-init` migrations and seed data; if you need to
refresh the permission cache after a migration, log in again. Full configuration and troubleshooting are in
[22 AI Workbench Guide](./22-ai-workbench-guide.md).

The knowledge graph (1.4) is optional and disabled by default: first run
`docker compose --profile graph up -d neo4j`, then set `IBOOT_AI_GRAPH_ENABLED` to `true` and start
`iboot-ai`, then call `POST /api/ai/graph/sync` as a super administrator to load the graph. See
[22 AI Workbench Guide](./22-ai-workbench-guide.md) §13 for details.

### 5.9 Access the API Documentation

After a successful startup, open:
```
https://localhost:5173/swagger-ui/index.html
```

Service ports require a client certificate. The portal's "System Tools → API Documentation" entry
presents the certificate through a same-origin proxy and opens in a new tab; do not connect directly to port
8080; the page aggregates all seven business modules (`iboot-system`, `iboot-auth`, `iboot-file`,
`iboot-job`, `iboot-monitor`, `iboot-notify`, `iboot-workflow`), switches modules at the top, and loads
document addresses through `/console/{service}/v3/api-docs`. For certificates and trust, see
[docs/zh/27](<./27-tls-zero-trust-guide.md>).

The database monitoring entry works the same way: after choosing a module on the portal's "Database
Monitoring (Druid)" page, open `/console/{service}/druid/index.html`.

**Swagger page features:**
- View API documentation
- Debug APIs online
- View request/response examples
- Authentication testing (JWT Token)

### 5.10 Health Checks

```bash
# Service ports require mTLS: include the local CA and the service client certificate
CURL="curl --cacert docker/certs/ca/rootCA.pem --cert docker/certs/services/system.pem --key docker/certs/services/system-key.pem"

# Check application health
$CURL https://localhost:8080/actuator/health
# Should return {"status":"UP"}

# View application details
$CURL https://localhost:8080/actuator/info

# View monitoring metrics
$CURL https://localhost:8080/actuator/metrics

# View database health
$CURL https://localhost:8080/actuator/health/db

# View Redis health
$CURL https://localhost:8080/actuator/health/redis
```

### 5.11 Backend Startup Verification

**Verification steps:**

1. **Check whether the process is running**
   ```bash
   jps -l | grep iboot
   # Should show something like: 12345 com.iboot.system.IBootSystemApplication
   ```

2. **Check the listening port**
   ```bash
   netstat -tlnp | grep 8080
   # Should show: tcp  0  0 0.0.0.0:8080  0.0.0.0:*  LISTEN  12345/java
   ```

3. **Check the log file**
   ```bash
   tail -f logs/iboot-system.log
   # Should show application startup success logs
   ```

4. **Test the authentication endpoint**
   ```bash
   # OIDC discovery document: reach the auth service through the portal HTTPS entry point
   curl -sS --cacert docker/certs/ca/rootCA.pem \
     https://localhost:5173/.well-known/openid-configuration \
     | jq '{issuer, authorization_endpoint, token_endpoint, jwks_uri}'
   ```
   Browser login uses the authorization code + PKCE flow: an unauthenticated visit to the portal is
   redirected to the auth service login page (`https://localhost:5173/login`), and after a successful
   login returns to the page that was originally requested. The old username/password login endpoint
   is retired and no longer serves as a client entry point.

5. **Check service governance components**
   - Sentinel Dashboard: <https://localhost:8858> (HTTPS + login, default `sentinel` / `sentinel123`);
   - Nacos console: <https://localhost:8849/next/> (login account `nacos`, password from
     `NACOS_ADMIN_PASSWORD` in `.env`);
   - Portal entry: after logging in, open "Microservice Governance"; the entry card shows the address
     and credentials and opens in a new tab;
   - Baseline rules: `bash scripts/sentinel-init.sh --verify`;
   - Rule and drill instructions are in [23 Microservice Foundation Guide §13](./23-microservice-foundation-guide.md).

## Frontend Startup

### 5.11 Install Dependencies

```bash
cd iboot-portal
cnpm install
# Or use cnpm (recommended in China)
cnpm install
# Or use yarn
yarn install
```

**Solution for slow dependency installation:**
```bash
# Use the Taobao mirror
cnpm config set registry https://registry.npmmirror.com
# Then reinstall
cnpm install
```

### 5.12 Configuration Files

**Development environment configuration (.env):**

Edit the `iboot-portal/.env` file:

```bash
# Application title
VITE_APP_TITLE=iBoot Admin

# API base path
VITE_API_BASE_URL=/iboot/api

# Whether to enable sourcemaps
VITE_SOURCE_MAP=true

# Version number
VITE_APP_VERSION=1.0.0

# OAuth2 / OIDC public issuer; Vite is the only entry point for host development
VITE_OIDC_ISSUER=https://localhost:5173
```

**Proxy and HTTPS (vite.config.ts):**

The complete configuration is in `iboot-portal/vite.config.ts`. Certificates are generated by
`scripts/tls-init.sh`; the key points are:

- The dev server starts with HTTPS using `docker/certs/portal.pem` and `portal-key.pem`.
- `/api`, `/iboot/api`, `/oauth2`, `/.well-known`, `/login` and the operations console are all
  reverse-proxied to `https://localhost:8088` / `https://localhost:8089` and present the portal client
  certificate (`ca` / `cert` / `key`); otherwise server-side mTLS rejects the connection.
- OIDC must preserve the original Host; the auth service generates public addresses from it;
  `/iboot/api` is rewritten to `/api`.
- Set `IBOOT_INTERNAL_TLS_ENABLED=false` to temporarily fall back to HTTP upstream for troubleshooting
  only.

### 5.13 Start the Development Server

```bash
# First use: generate the local CA, certificates and Java trust store, and install the CA into the browser trust store (one time)
scripts/tls-init.sh
CAROOT=docker/certs/ca mkcert -install

# Start the backend and the portal dev server together (HTTPS)
scripts/dev-init.sh --frontend
```

You can also start only the frontend (the backend is already running via `dev-init.sh`):

```bash
cd iboot-portal
cnpm run dev
```

**After a successful startup, the console shows:**
```
  VITE v5.4.21  ready in 339 ms

  ➜  Local:   https://localhost:5173/
  ➜  Network: https://192.168.1.100:5173/
  ➜  press h + enter to show help
```

### 5.14 Access the Application

Open the browser and visit:
```
https://localhost:5173
```

The browser must trust the local CA; without `mkcert -install` it shows a certificate warning. See
[docs/zh/27](<./27-tls-zero-trust-guide.md>) for certificates, trust distribution and troubleshooting.

Default login account:
```
Username: admin
Password: admin123456
```

**After a successful login, the system will:**
1. Store the JWT Token in localStorage
2. Load user information and permissions
3. Generate the sidebar menu dynamically
4. Redirect to the dashboard page

### 5.15 Build the Production Version

```bash
cd iboot-portal
cnpm run build
# Or
yarn build
```

**Build options:**
```bash
# Preview the production build
cnpm run preview

# Type check
cnpm run type-check

# Code formatting
cnpm run format

# ESLint check
cnpm run lint

# ESLint auto-fix
cnpm run lint:fix
```

The build output is in the `dist/` directory.

### 5.16 Frontend Startup Verification

**Verification steps:**

1. **Check whether the process is running**
   ```bash
   lsof -i :5173
   # Should show the Vite dev server process
   ```

2. **Test page access**
   ```bash
   curl --cacert docker/certs/ca/rootCA.pem https://localhost:5173
   # Should return HTML; without the CA, certificate verification must fail
   ```

3. **Test the API proxy**
   ```bash
   curl --cacert docker/certs/ca/rootCA.pem https://localhost:5173/iboot/api/actuator/health
   # Should return the backend health check result
   ```

4. **Check the browser console**
   - Open the browser developer tools
   - Visit https://localhost:5173
   - Check the Console for errors
   - Check whether Network requests are normal

## Database Initialization

### 5.17 Automatic Initialization (Recommended)

`scripts/dev-init.sh` runs `iboot-db-init` before starting services, completing database creation,
table creation and seed data in one step; then `mysql-users-init` creates per-service accounts and
`mysql-grants-init` tightens them to table-level grants.

### 5.18 Manual Initialization

See [§5.7](#57-database-migration). When running only `iboot-db-init` manually, you must also run
`mysql-users-init.sh` and `mysql-grants-init.sh`; otherwise the business services have no dedicated
accounts or permissions.

### 5.19 Initialize Data

Default administrator accounts, menus, roles and dictionaries are written by `V1__baseline.sql`.

To insert manually:
```sql
INSERT INTO sys_user (username, password, nickname, status)
VALUES ('admin', '$2a$10$...', 'Administrator', 1);

INSERT INTO sys_role (role_code, role_name, status)
VALUES ('admin', 'Super Administrator', 1);

INSERT INTO sys_user_role (user_id, role_id) VALUES (1, 1);
```

## Docker Deployment

Full-stack containerization is handled by `scripts/docker-deploy.sh` and `docker/docker-compose.yml`;
the authoritative description of image builds, service inventory, ports and troubleshooting is in
[`docker/README.md`](../../docker/README.en.md).

### 5.20 Start All Services

```bash
# Core + observability (default)
scripts/docker-deploy.sh up

# Core components only
scripts/docker-deploy.sh up core
```

The command builds the backend and frontend images, starts Compose, and polls service health.

### 5.20.1 Default Object Storage Configuration

Full Docker deployments use Silo object storage by default:

| Item | In containers | Host development |
|------|--------|------------|
| Storage type | `silo` (fixed in Compose) | `silo` (the post-migration `sys_config` default) |
| Internal endpoint | `https://silo:9000` | `https://localhost:9000` |
| Presigned endpoint | `https://localhost:9000` | `https://localhost:9000` |

- The in-container endpoint is injected by `x-app-env` in `docker-compose.yml` and does not inherit the
  `localhost` value from `.env`;
- For host development with local disk, set `IBOOT_FILE_STORAGE_TYPE=local` in `.env`; Docker stays
  fixed on `silo`;
- After changing the storage type, restart `iboot-file`, `iboot-system` and `iboot-job`, because the
  strategy is selected at startup;
- Changing the type does not migrate existing local files; export old files first, or switch the
  storage type back to `local` and restart;
- Production injects `IBOOT_FILE_SILO_ENDPOINT`, `IBOOT_FILE_SILO_PUBLIC_ENDPOINT` and credentials
  through environment variables; public presigned addresses must use HTTPS.

### 5.20.2 Tempo Trace Entry

The portal's "Observability Platform → Tempo Tracing" entry (permission code `monitor:tempo`) opens
Grafana Explore in a new tab (kiosk mode) with the data source fixed to `tempo`. Grafana (3000) and
Tempo (3200, HTTPS) must be running; the Grafana address is read from `sys_config` key
`sys.grafana.monitor.url`. Tempo has no separate query UI; trace search, TraceQL and the service graph
are all done in Grafana Explore.

### 5.21 Check Service Status

```bash
scripts/docker-deploy.sh status
```

### 5.22 View Logs

```bash
scripts/docker-deploy.sh logs iboot-system
```

### 5.23 Stop Services

```bash
scripts/docker-deploy.sh down
```

### 5.24 Clean Up Data

```bash
scripts/docker-deploy.sh purge --yes
```

> **Warning:** This operation deletes all persistent data volumes; use it with care.

### 5.25 Build Docker Images

The backend uses the shared template `docker/Dockerfile.backend`, database initialization uses
`docker/Dockerfile.dbinit`, and the frontend uses `iboot-portal/Dockerfile`; `docker-deploy.sh up`
already includes the build step, so no manual `docker build` is needed.

### 5.26 Start the Application with Docker

All services are orchestrated by Compose; there is no separate `docker run`. Private configuration is
injected through the root `.env`.

## Troubleshooting

### 5.27 Backend Startup Failure

**Problem 1: Port already in use**
```
Port 8080 was already in use.
```

**Solution:**
```bash
# Find the process using the port
lsof -i :8080
# Kill the process
kill -9 <PID>

# Or change the port in the configuration
server:
  port: 8081
```

**Problem 2: Database connection failure**
```
com.mysql.cj.jdbc.exceptions.CommunicationsException: Communications link failure
```

**Solution:**
1. Check whether MySQL is running: `docker ps | grep mysql` or `systemctl status mysqld`
2. Check whether the database connection configuration is correct
3. Check the firewall settings

**Problem 3: Redis connection failure**
```
io.lettuce.core.RedisConnectionException: Unable to connect to localhost:6379
```

**Solution:**
1. Check whether Redis is running: `docker ps | grep redis` or `systemctl status redis`
2. Check the Redis configuration: `redis-cli ping` should return `PONG`

### 5.28 Frontend Startup Failure

**Problem 1: Dependency installation failure**
```
npm ERR! code ERESOLVE
```

**Solution:**
```bash
# Clean the cache
cnpm cache clean --force
# Remove node_modules
rm -rf node_modules package-lock.json
# Reinstall
cnpm install
```

**Problem 2: Dev server startup failure**
```
Error: listen EADDRINUSE: address already in use 0.0.0.0:5173
```

**Solution:**
```bash
# Find the process using the port
lsof -i :5173
# Kill the process
kill -9 <PID>

# Or change the port in vite.config.ts
server: {
  port: 3001
}
```

**Problem 3: Proxy request failure**
```
Error: connect ECONNREFUSED 127.0.0.1:8080
```

**Solution:**
1. Confirm that the backend service is running
2. Check the `target` address in the proxy configuration in `vite.config.ts`
3. Check the address and port the backend service listens on

### 5.29 Docker-Related Problems

**Problem 1: Container startup failure**
```
Error starting userland proxy: listen tcp4 0.0.0.0:3306: bind: address already in use
```

**Solution:**
```bash
# Stop the local MySQL service
sudo systemctl stop mysqld

# Or change the port in docker-compose.yml
ports:
  - "3307:3306"
```

**Problem 2: Containers cannot reach each other**
```
Unable to connect to mysql:3306
```

**Solution:**
1. Ensure all services are on the same Compose network
2. Use the service name instead of localhost (for example, `mysql` instead of `127.0.0.1`)
3. Check the network configuration: `docker network ls`

### 5.30 Login Problems

**Problem: Cannot log in**
```
Login failed: incorrect username or password
```

**Solution:**
1. Confirm that the database was initialized correctly
2. Check whether the default account exists:
   ```sql
   SELECT * FROM sys_user WHERE username = 'admin';
   ```
3. Check whether the password was encrypted correctly (BCrypt)
4. Check the backend logs to locate the specific error

**Problem: No permission after login**
```
403 Forbidden
```

**Solution:**
1. Check whether the user has been assigned a role
2. Check whether the role has been assigned menu permissions
3. Clear the browser cache and log in again

## Related Documentation

### 5.31 Further Reading

- **[09 Backend Architecture](./09-backend-architecture.md)** - DDD layered architecture and core module design
- **[10 Backend Configuration](./10-backend-configuration.md)** - Detailed descriptions of all configuration items, including data sources, Redis, JWT and more
- **[11 Observability](./11-observability.md)** - Monitoring and operations deployment, including Prometheus and Grafana guides
- **[08 Deployment Guide](./08-deployment.md)** - Containerization, production deployment and CI/CD entry points
- **[23 Microservice Foundation Guide](./23-microservice-foundation-guide.md)** - Service inventory, Nacos, gateway and regression scripts
- **[27 TLS and Zero Trust Guide](<./27-tls-zero-trust-guide.md>)** - Local CA, certificate trust and troubleshooting
- **[ROADMAP](../../ROADMAP.md)** - The five Native lines and next steps (Chinese)
