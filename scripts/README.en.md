# Script Index

> Language: [English](./README.en.md) · [中文](./README.md)

This directory groups scripts by purpose: development, deployment and regression. All scripts run from the
repository root and read private configuration from the root `.env` (template in `.env.example`).

## Development and Initialization

| Script | Purpose |
|---|---|
| `dev-init.sh` | One-command local environment: middleware → build as needed → `iboot-db-init` creates the database and tables → MySQL accounts and table-level grants → start eight business services, gateway and operations console → wait for health. Supports `--frontend`, `--status`, `--stop`, `--down`, `--purge`. |
| `tls-init.sh` | Generate the local TLS CA, portal/service/client certificates and Java trust store; certificates are written to `docker/certs/` by default. Supports `--force` re-signing and `--check` for remaining validity only. Browser trust requires a separate one-time `mkcert -install`. |
| `tls-rotate.sh` | Certificate rotation: `--check` only checks and re-signs/distributes when the threshold is met; `--restart <mode>` controls whether services restart. |
| `tls-rotate-schedule.sh` | Install/uninstall/inspect the certificate rotation schedule; prefers a systemd user timer and falls back to a marked crontab; `--scheduler docker` uses the opt-in `tls-rotate` compose profile. |
| `tls-ca-rotate.sh` | Three-phase CA rotation (prepare/activate/finalize): trust-bundle transition, leaf re-signing, old CA convergence; supports `--restart rolling`. |
| `build.sh` | One-command frontend/backend build. Arguments: `all` (default), `frontend`, `backend`, `help`. |
| `native-gateway.sh` | C8 spike: GraalVM native build / run / measure for the gateway; not part of default builds, Compose or Helm. |
| `mysql-users-init.sh` | Idempotently create per-service MySQL/Redis/Nacos accounts and the exporter read-only account. |
| `mysql-grants-init.sh` | Tighten grants to table level per `mysql-table-grants.tsv`; first `REVOKE ALL`, then grant read-only and each service's write tables. |
| `mysql-table-grants.tsv` | Per-service writable table list; wildcards such as `ACT_*`, `FLW_*` and `QRTZ_*` are expanded by the script through `information_schema`. |
| `es-users-init.sh` | Create dedicated Elasticsearch accounts and set passwords. |
| `nacos-init.sh` | Initialize Nacos authentication and namespaces. |
| `sentinel-init.sh` | Write Sentinel baseline rules (Nacos is the authoritative source). |
| `silo-init.sh` | Initialize the Silo root account, service buckets and access keys. |
| `spire-up.sh` / `spire-down.sh` | Start/stop SPIRE Server, Agent and demo workloads; `dev-init.sh` starts SPIRE by default for service SVIDs, and `spire-down.sh` deletes only SPIRE containers, keeping the main stack. |
| `spire-svid-sync.sh` | Register SVID entries for the ten services, fetch certificates and merge the SPIRE CA into the trust bundle; `--refresh` re-fetches, `--status` shows validity and SANs, `--check` applies the refresh threshold. |
| `docker-svid-refresh.sh` | Full Compose mode SVID refresh: recreate `svid-*` sidecars to write named volumes, then rolling-restart the ten deployable service containers. |
| `svid-refresh-schedule.sh` | SVID expiry check and refresh scheduling: systemd user timer or cron daily check, refreshing the host or Compose stack only below the threshold; results go to logs and Prometheus text metrics. |
| `tls-ca-orchestrate.sh` | Cross-host schedule installation/inspection and CA phase orchestration: dry-run by default, only `--execute` runs over SSH; guarantees prepare→activate→finalize progress by host group. |
| `host-loopback-relay.py` | TCP relay when native Docker cannot reach the host loopback: binds only the Docker bridge gateway and forwards to `127.0.0.1:8080-8089`. |
| `apm/` | SkyWalking comparison experiment: `fetch-agent.sh` downloads the agent, `measure.sh` samples, `verify.sh` performs dual-backend acceptance. |

## Deployment

| Script | Purpose |
|---|---|
| `docker-deploy.sh` | Full-stack Docker entry: stop host processes → SVID initialization (default) → ensure base images → build the shared builder → build runtime images → start Compose and wait for health. Supports `up [core\|observability\|graph\|full]`, `status`, `logs`, `down`, `purge --yes`; `IBOOT_SVID_ENABLED=false` falls back to mkcert. |
| `pull-docker-images.sh` | Pull build and runtime images from Docker Hub (object storage uses pgsty/silo) for `docker-deploy.sh` and Compose. |
| `kind-cluster.sh` | Local Kind cluster (C2/C3): `preflight` checks tools, node image and the `prometheus` client certificate, `up` creates the cluster and installs Calico / ingress-nginx / metrics-server / Prometheus / Prometheus Adapter / local-path plus the host access channel, `down`/`status`/`relay`, and `secrets` generates per-service `k8s/values/secrets.local.yaml` (including the auth signing JWK). |
| `kind-images.sh` | Build all business services, gateway, operations console and portal images (portal via its own Dockerfile), load them into Kind nodes and write `k8s/kind/generated-images.yaml` without an image registry. |
| `kind-load-test.sh` | Local Kind elasticity validation (C6 local): load-tests business APIs through the portal entry, reusing the `regress/lib.sh` authorization-code + PKCE login by default; supports `--duration`, `--concurrency`, `--path`, `--entry`, `--cacert`, `--token` and reports throughput, latency and error statistics, exiting non-zero on non-2xx or transport errors. |

## Regression

Regression scripts require the eight business services, gateway, operations console and middleware to be
running; detailed usage is in `docs/zh/23-微服务底座操作指南.md` (Chinese).

In TLS environments regression goes through the host HTTPS portal (`https://localhost:5173`) by default, so
host development must first run `dev-init.sh --frontend` to start the portal dev server; full Docker
deployment overrides to `https://localhost` and requires a healthy portal container. Certificates are
verified with `REG_CACERT` (default `docker/certs/ca/rootCA.pem`); `-k` bypass is forbidden.

The backup case in full Docker regression requires mounting the Docker socket for `iboot-job` and enabling
`IBOOT_BACKUP_ENABLED`; the default Docker deployment disables backups, so this case fails, which is a
registered deployment limitation (see [`docker/README.md`](../docker/README.en.md)).

### Regression Layers

| Layer | Scripts | Dependency | Timing |
|---|---|---|---|
| Contract snapshot | `regress.sh` + `api-snapshot.sh` | 8 services running | Scheduled / manual |
| Path conservation | `path-conservation.sh` | `golden/` + `migrations.txt` | Full-stack regression |
| Route coverage | `route-coverage.sh` | `golden/` + `routes.txt` | PR (static) |
| Behavioral regression | `smoke.sh` + `permission-matrix.sh` | Full stack | Scheduled / manual |
| Security boundaries | TLS / authorization / least privilege / exposure and other focused scripts | Full stack + certificates | Scheduled / manual |

CI PR jobs run route coverage, the build and gateway tests; bilingual documentation checks and image/Helm manifest gates are handled by `docs-i18n.yml` and `images-helm.yml`, see [docs/en/08 §8.18](<../docs/en/08-deployment.md>). Scheduled/manual jobs first bring up the full stack with `dev-init.sh`, then run `regress.sh`. Temporary snapshots go to `regress/.tmp/`, which is not committed.

### Regression Scripts

`regress.sh` is the only entry; it runs in this order and exits non-zero on any failure:

| Stage | Script | Purpose |
|---|---|---|
| 1 | `api-snapshot.sh` | Export service OpenAPI snapshots and normalize them into baselines. |
| 2 | `path-conservation.sh` | Verify the path union is conserved before and after service migration. |
| 3 | `route-coverage.sh` | Every API path resolves to exactly one routing rule. |
| 4 | `tls.sh` | Public-entry TLS: certificates, protocol versions, plaintext redirects, issuer and callback consistency. |
| 5 | `internal-tls.sh` | Internal TLS: service ports, gateway→service, JWKS, MySQL/Redis/Silo/Nacos/Neo4j negative matrix. |
| 5b | `service-authz.sh` | Service-to-service path-authorization matrix and 403 behavior. |
| 5c | `opa-authz.sh` | OPA health, policy unit tests, Java client and fail-closed. |
| 6 | `observability-tls.sh` | Grafana/Kibana/Alertmanager/Thanos and other console TLS. |
| 6b | `exporter-mtls.sh` | Exporter client certificates and Prometheus scraping. |
| 7 | `tls-cert-monitor.sh` | Certificate expiry metrics and alert rules. |
| 7a | `spire-svid-monitor.sh` | SPIRE health probes, SVID metrics, fault injection and Alertmanager routing. |
| 7b | `tls-rotate.sh --check` | Certificate rotation check mode (no re-signing). |
| 7c | `tls-rotation-schedule.sh` | Rotation schedule install/uninstall/status (temporary HOME and fake commands). |
| 8 | `middleware-auth.sh` | MySQL/Redis/ES/Kafka/RocketMQ authentication and unauthorized rejection. |
| 8a | `middleware-least-privilege.sh` | Table-level and Redis key-level least privilege. |
| 8b | `rocketmq-acl.sh` | RocketMQ ACL accounts and topic permissions. |
| 8c | `rocketmq-server-auth.sh` | RocketMQ server certificate verification compatibility layer. |
| 9 | `log-search-tls.sh` | ES HTTPS/authentication, Kafka SSL-only, full Logstash path. |
| 10 | `exposure.sh` | Host exposure surface and network segmentation. |
| 10b | `host-loopback.sh` | Host processes and relay bind loopback only. |
| 11 | `plaintext-audit.sh` | Default addresses and plaintext fallback audit. |
| 12 | `smoke.sh` | Critical paths: login, user, file, push, job, backup, approval. |
| 12b | `spire-svid.sh` | SPIRE Workload API and demo SVID. |
| 12c | `tls-rotate-scheduler.sh` | Certificate rotation scheduling configuration and one-off container check. |
| 12d | `ca-rotation.sh` | Three-phase CA rotation and prepared/activated rollback (temporary certificate directory). |
| 12e | `silo-client-cert.sh` | Silo client certificate exchange for temporary credentials. |
| 12f | `nacos-namespace-isolation.sh` | Nacos configuration namespace isolation. |
| 12g | `spire-svid-services.sh` | SVID SANs, validity and mTLS health for the ten services. |
| 12h | `compose-svid.sh` | Compose SVID overlay, sidecar images and single-service certificate retrieval. |
| 12i | `svid-refresh-schedule.sh` | SVID refresh schedule installation, idempotency, check/refresh paths, locks and metrics. |
| 12j | `tls-rotate-svid.sh` | `tls-rotate` restart-path delegation on a Compose SVID stack. |
| 12k | `tls-ca-orchestrate.sh` | Cross-host checklist order, dry-run, execution order, stop-on-failure and inspection. |
| 12l | `slo.sh` | SLO recording rules and dashboard provisioning, and gateway/system short-window SLI series existence. |
| 13 | `permission-matrix.sh` | Role × endpoint × expected result permission-boundary matrix. |

Standalone acceptance scripts (not on the `regress.sh` main path):

| Script | Purpose |
|---|---|
| `seata.sh` | Seata AT cross-service acceptance: normal commit, insufficient quota, post-failure rollback, TC/RM unavailable, concurrency and idempotency. |
| `seata-tcc.sh` | Seata TCC quota transfer acceptance: normal transfer, cancel after Try, empty rollback, concurrency, permissions, TC/system unavailable. |
| `trace-chain.sh` | Query a trace by TraceID and verify expected services appear. |
| `cli.sh` | Developer CLI end-to-end acceptance. |
| `token-exchange.sh` | S1 token-exchange acceptance: successful exchange, audience/scope narrowing, audience mismatch, allow-list and client credentials. |
| `log-pipeline.sh` | Standalone Kafka → Logstash → ES log pipeline acceptance. |
| `equivalence.sh` | One-off migration-window check: record from the old implementation before migration, replay through the gateway after. |

> `equivalence.sh` golden files depend on database row IDs, timestamps and backup hashes at recording time
> and are valid only during an "old implementation → new implementation" migration window. Daily regression
> writes new data, and differences are state drift; do not use `--record` to overwrite historical baselines
> to remove differences.

## Historical Scripts

The one-off SQL migration scripts used by the five service splits and the old system-level dependency
installation scripts have been deleted. To look back:

```bash
git log --all --diff-filter=D -- 'scripts/*.sql'
```

The `*-equivalence.json` files under `scripts/regress/golden/` are baselines rewritten at that time and are
still used by `equivalence.sh`; they are not historical scripts.
