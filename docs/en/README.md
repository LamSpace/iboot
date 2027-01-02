# iBoot Documentation

> Language: [English](./README.md) · [中文](../zh/README.md)

The Chinese version is the source of truth. English documents are kept in sync by
`scripts/check-docs-i18n.sh` and the `docs-i18n` CI check.

This directory is the entry point for English documentation, mirroring the Chinese tree in `docs/zh/`. The root README keeps the project
highlights, quick start and navigation; the architecture stance, current maturity and future direction
are in [ROADMAP](../../ROADMAP.md) (Chinese). Version, startup, deployment and service topology are
maintained by the documents in the tables below, so the same fact is not copied in several places.

## Reading Paths

| Scenario | Suggested order |
|---|---|
| First contact with the project | [Project home](../../README.md) → [01 Project Overview](./01-project-overview.md) → [05 Quick Start](./05-quick-start.md) → [04 Feature Modules](./04-feature-modules.md) |
| Architecture stance and next steps | [ROADMAP](../../ROADMAP.md) (Chinese) → [01 Project Overview](./01-project-overview.md) → [03 Architecture](./03-architecture.md) |
| Backend development | [02 Tech Stack](./02-tech-stack.md) → [03 Architecture](./03-architecture.md) → [09 Backend Architecture](./09-backend-architecture.md) → [10 Backend Configuration](./10-backend-configuration.md) |
| Operations and deployment | [08 Deployment Guide](./08-deployment.md) → [`docker/README.en.md`](../../docker/README.en.md) → [11 Observability](./11-observability.md) |
| Command line and automation | [25 Developer CLI Guide](./25-developer-cli-guide.md) → [26 CI and PAT](./26-ci-and-pat.md) → [06 API Integration](./06-api-integration.md) |

## Documentation

### Getting Started

| Document | Description |
|---|---|
| [01 Project Overview](./01-project-overview.md) | Project introduction, goals, technology rationale and business value |
| [02 Tech Stack](./02-tech-stack.md) | Frontend/backend stack, databases and middleware, version matrix |
| [03 Architecture](./03-architecture.md) | Module topology, DDD layers, data flow, permission model and caching |
| [04 Feature Modules](./04-feature-modules.md) | System management, organization, messages, approvals, AI workbench and more |
| [05 Quick Start](./05-quick-start.md) | Environment setup, local startup, frontend startup, database initialization, Docker deployment and troubleshooting |

### Development

| Document | Description |
|---|---|
| [06 API Integration](./06-api-integration.md) | API conventions, authentication, request wrappers, versioning and endpoint inventory |
| [07 Database Design](./07-database-design.md) | Table structures, relationships, indexes, data dictionary and schema ownership |
| [09 Backend Architecture](./09-backend-architecture.md) | DDD layers, core modules, security, caching, SSE, storage and search |
| [10 Backend Configuration](./10-backend-configuration.md) | Data sources, Redis, MyBatis, Flyway, Quartz, JWT, Actuator and more |
| [12 Two-Level Cache Design](./12-two-level-cache.md) | Caffeine + Redis two-level cache and distributed consistency |
| [13 CloudEvents Integration](./13-cloudevents.md) | CloudEvents 1.0 envelope, endpoint coverage and response examples |
| [14 MapStruct Integration](./14-mapstruct.md) | Object mapping conventions and best practices |
| [15 SSE Push Integration](./15-sse-push.md) | SSE push, cluster broadcast, reconnection and metrics |
| [16 Virtual Threads Guide](./16-virtual-threads.md) | JDK 25 virtual thread principles, configuration and best practices |
| [17 Internationalization Design](./17-i18n-design.md) | Overall vue-i18n and MessageSource design |
| [18 Internationalization Development Guide](./18-i18n-development-guide.md) | Translation key conventions, `t()` and `I18nUtil` usage |
| [19 JavaDoc Standard](./19-javadoc-guide.md) | Java comment style, depth budget and review checklist |
| [25 Developer CLI Guide](./25-developer-cli-guide.md) | CLI installation, login, contexts, read/write commands, exit codes and security boundary |
| [26 CI and Personal Access Tokens](./26-ci-and-pat.md) | PAT issuance, GitHub Actions examples, rotation, revocation and permission snapshots |

### Operations

| Document | Description |
|---|---|
| [08 Deployment Guide](./08-deployment.md) | Environment configuration, local deployment, containerization, production deployment and CI/CD |
| [11 Observability](./11-observability.md) | Metrics, logs, alerting, SLO, Grafana dashboards and tracing |
| [20 Notification Guide](./20-notification-guide.md) | In-app, email, DingTalk and SMS channels with failure retry |
| [21 Backup and Restore Guide](./21-backup-restore-guide.md) | Enabling backups, encrypted storage, restore drills and troubleshooting |
| [22 AI Workbench Guide](./22-ai-workbench-guide.md) | Model configuration, RAG, LLM Wiki knowledge compilation, agents, knowledge graph and quota |
| [23 Microservice Foundation Guide](./23-microservice-foundation-guide.md) | Regression baseline, Nacos, gateway, tracing, Sentinel, Seata, least privilege, OPA and SPIRE |
| [24 SkyWalking vs. Tempo](./24-skywalking-tempo-comparison.md) | Auxiliary APM stack startup, dual-backend acceptance, agent overhead and selection conclusion |
| [27 TLS and Zero Trust Guide](./27-tls-zero-trust-guide.md) | Local CA/certificates, public origins, client trust, mTLS, SPIFFE/OPA, acceptance, troubleshooting, rotation and rollback |
| [28 TLS and Zero Trust Baseline](./28-tls-zero-trust-baseline.md) | Current scope, cleared action items and registered exceptions (owner/trigger/review date) |
| [29 Consumer-Driven Contract Testing](./29-consumer-driven-contract-testing.md) | Consumer-driven contracts, provider build-time verification, stub-based consumer tests and the CI gate |
| [30 Service Boundary Review](./30-service-boundary-review.md) | M2 EventStorming: events/commands/aggregates, cross-service call inventory and boundary hotspots for two core chains |
| [31 SLO Burn-Rate Alerts and Runbook](./31-slo-burn-rate-alerts-runbook.md) | Burn-rate tiers, alert criteria, Alertmanager routing, diagnosis and recovery, local drills |
| [32 Log Sanitization and Credential Rotation](./32-log-sanitization-and-credential-rotation.md) | Log context leakage, historical field cleanup, Kafka credential rotation and old-buffer handling |
| [33 Local Kind and Helm Deployment](./33-local-kind-helm-deployment.md) | C2/C3 local Kind cluster, full-stack Helmfile release with portal as sole entry, rolling update, NetworkPolicy and elasticity acceptance |

### Historical Evidence

| Document | Description |
|---|---|
| [Spike Report Index](./spike/README.md) | Selection and gate conclusions from archived changes; executable projects have been removed |
| [AI 1.1 Spike Report](./spike/ai-1.1-spike-report.md) | Spring AI and Bailian OpenAI-compatible endpoint, thinking switch and latency baseline |
| [AI 1.3 Spike Report](./spike/ai-1.3-spike-report.md) | AgentScope tool registration, victools conflict and streaming events |
| [Flowable 8 Spike Report](./spike/flowable-8-spike-report.md) | Flowable 8 hard gates, dependencies, metrics and production open items |
| [Knowledge Graph 1.4 Report](./spike/graph-1.4-report.md) | Neo4j version compatibility, memory and constraint verification |
| [Phase 2.0 Gate Spike Report](./spike/microservice-2-0-spike-report.md) | Spring Cloud Alibaba, Nacos and Sentinel gates plus cross-service TraceID |
| [Seata 2.5.0 Compatibility Spike Report](./spike/seata-2.5-spike-report.md) | Seata AT commit/rollback, fail-closed behavior and resourceId constraints |
| [Seata TCC Spike Report](./spike/seata-tcc-spike-report.md) | TCC over HTTP, non-proxied data source and empty rollback |
| [TLS and Zero Trust Spike Report](./spike/tls-zero-trust-spike-report.md) | B0 feasibility by component, Nacos traps and RocketMQ/Seata boundaries |
| [B3 Log and Search Plane TLS Report](./spike/log-search-tls-spike-report.md) | Elasticsearch, Kafka, Logstash, Kibana, Grafana, exporter and RocketMQ Proxy TLS |

### Repository Guides

| Document | Description |
|---|---|
| [Docker Deployment](../../docker/README.en.md) | Compose service inventory, ports, volumes, networks, accounts and troubleshooting |
| [Script Index](../../scripts/README.en.md) | Development, deployment and regression script inventory |

## Project Structure

```
iboot/
├── pom.xml                  # Parent POM aggregating 16 Maven modules
├── bin/iboot                # Developer CLI launcher
├── docker/                  # Compose orchestration, image templates and middleware configuration
├── scripts/                 # Development, deployment and regression scripts
├── docs/                    # This documentation directory
├── openspec/                # Capability contracts and change records
├── iboot-kernel/            # Shared kernel library, not deployed independently
├── iboot-service-authz/     # Service-to-service authorization library (mTLS identity + OPA), not deployed independently
├── iboot-sentinel/          # Governance metrics bridge library, not deployed independently
├── iboot-logging/           # Shared logging library, not deployed independently
├── iboot-cli/               # Developer command-line tool, not deployed independently
├── iboot-db-init/           # Database creation and centralized migrations, exits after running
├── iboot-system/            # System domain :8080
├── iboot-ai/                # AI workbench :8081
├── iboot-file/              # File service :8082
├── iboot-auth/              # Auth service :8083
├── iboot-notify/            # Messages and notifications :8084
├── iboot-job/               # Scheduling and backup :8085
├── iboot-workflow/          # Approval workflow :8086
├── iboot-monitor/           # Monitoring and logs :8087
├── iboot-gateway/           # Gateway :8088
├── iboot-ops/               # Operations console :8089
└── iboot-portal/            # Frontend (Vue 3 + Vite)
```

## Startup Entries

```bash
# Local development: middleware → Sentinel Dashboard/rules → db-init → eight business services, gateway and operations console
scripts/dev-init.sh

# Also start the frontend dev server
scripts/dev-init.sh --frontend

# Full-stack containerization (build + Compose + health checks)
scripts/docker-deploy.sh up
```

Frontend dependencies are installed with `cnpm`, the API base path is `/iboot/api`, and the development
entry point is `https://localhost:5173`; see [05 Quick Start](./05-quick-start.md) for details.
The authoritative container deployment guide is [`docker/README.md`](../../docker/README.en.md); for
certificates and trust, see [27 TLS and Zero Trust Guide](<./27-tls-zero-trust-guide.md>).

## Documentation Maintenance Conventions

- The root [README](../../README.md) and the Chinese README only maintain project
  highlights, quick start and navigation; details live in this directory and are not copied into one page.
- The current version is defined by [02 Tech Stack](./02-tech-stack.md); [ROADMAP §9](../../ROADMAP.md)
  only maintains locked baselines, upgrade constraints and the "verify the version before adding an item"
  list (Chinese).
- Future evolution, maturity and trade-offs are maintained only in [ROADMAP](../../ROADMAP.md)
  (Chinese); individual documents link to it rather than writing another roadmap.
- Development startup is maintained only in [05 Quick Start](./05-quick-start.md).
- Container orchestration and images are maintained only in [`docker/README.md`](../../docker/README.en.md);
  [08 Deployment Guide](./08-deployment.md) only provides an entry point.
- Architecture diagrams and module topology are maintained in [03 Architecture](./03-architecture.md);
  the authoritative list of service registration names, ports and call relationships is in
  [23 Microservice Foundation Guide](./23-microservice-foundation-guide.md); schema ownership and table
  structures are maintained in [07 Database Design](./07-database-design.md).
- Service counting: **eight business services** (system / ai / file / auth / notify / job / workflow / monitor)
  **+ gateway + operations console = ten deployable services**; `iboot-kernel`, `iboot-service-authz`,
  `iboot-logging` and `iboot-sentinel` are shared libraries, `iboot-db-init` is a one-off task, and
  `iboot-cli` is a developer tool; none are counted.
- The local CA, certificates, public issuers and client trust are maintained only in
  [27 TLS and Zero Trust Guide](<./27-tls-zero-trust-guide.md>).
- No per-module README is created; module facts converge into the documents above.

## License

Licensed under the Apache License, Version 2.0. See [LICENSE](../../LICENSE) for details.
