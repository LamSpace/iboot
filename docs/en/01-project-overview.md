# 01 Project Overview

> Language: [English](./01-project-overview.md) · [中文](../zh/01-项目概述.md)

> This document answers "what the project is, why it is built this way, and where it stands now".
> Full capabilities are in [04 Feature Modules](./04-feature-modules.md), architecture details are in
> [03 Architecture](./03-architecture.md), and the unfinished roadmap with acceptance criteria is in
> [ROADMAP](../../ROADMAP.md) (Chinese).

## 1. Project Introduction

iBoot is a hands-on engineering project that uses an admin system as its vehicle and the "five Natives"
as its engineering goals: on a working general-purpose management platform, it turns microservice
boundaries, zero trust, AI as an execution unit, observability and cloud-native delivery into
engineering capabilities with acceptance criteria, one by one.

- **Runtime shape**: a Vue 3 portal + gateway + eight business services + operations console, ten
  deployable services in total; services discover each other through Nacos, and the frontend only
  accesses the portal's public entry point.
- **Technical baseline**: Java 25 (virtual threads), Spring Boot 4.0.3, Spring Framework 7,
  Spring Cloud 2025.1.0, Spring Cloud Alibaba 2025.1.0.0, and Vue 3.4
- **Data and middleware**: MySQL 8.4, Redis 8.8, Elasticsearch 9.5, Silo (MinIO-compatible),
  Nacos, RocketMQ, Kafka, Seata, Flowable, Neo4j.
- **Security baseline**: OAuth2/OIDC + PKCE, service-to-service mTLS, SPIFFE, OPA, per-service
  database accounts, three-phase CA rotation and automatic SVID refresh.
- **Current focus**: the Security Native B0–B6 baseline and token exchange are complete; the Agent Native chat, RAG,
  orchestration, knowledge graph, skill library, MCP client and cross-service triggers are complete; the Cloud Native
  local Kind/Helm baseline, local elasticity validation and PR image/Helm gates are in place; multi-client sessions,
  WeChat Mini Program identity, ACK productionization and LLM Wiki knowledge compilation are next.

> The project is not a production-grade product. It pursues reproducible, verifiable engineering
> criteria; capability boundaries, trigger conditions and trade-offs are recorded in
> [ROADMAP](../../ROADMAP.md) (Chinese) and are not repeated in this overview.

## 2. The Five Natives

| Capability line | Definition in this project | Current maturity | Next |
|---|---|---|---|
| **Agent Native** | AI is a first-class execution unit of the system, not an add-on | Chat, RAG, governed tool orchestration, the knowledge graph, the skill library, the MCP client, graph orchestration and cross-service triggers are in place; knowledge compilation has not started | LLM Wiki knowledge compilation (after a RAG evaluation baseline) |
| **Cloud Native** | The runtime environment is defined by declarative configuration, reproducible and auditable | The local Compose and Kind/Helm full-stack baseline, local CPU HPA/PDB/resource tuning and PR image/Helm manifest gates are in place; all runtime images are non-root; gateway native feasibility validation is complete (Conditional, not promoted) | ACR push and ACK release, custom QPS metrics, Argo CD |
| **Security Native** | Every call is verified; being on the internal network grants no trust | B0–B6, OAuth2/OIDC, mTLS/SPIFFE, OPA, certificate rotation and RFC 8693 token exchange are complete; multi-client sessions have not started | Multi-client sessions, WeChat Mini Program identity |
| **Micro Service Native** | Service boundaries are driven by the domain model, and boundary quality is verifiable | The split, governance, Seata AT/TCC, outbox, contract tests and the EventStorming boundary review are complete; audit-log sharding (M3b-2) is implemented and passed the maintenance-window/rollback rehearsal | Shard expansion and legacy cleanup |
| **SRE Native** | Alerts and operations are driven by SLOs and error budgets | Metrics, logs, tracing, alerting, backup drills, the SLI/SLO baseline, burn-rate alerts/Runbooks and trace-log correlation are complete; cloud and cost observability have not started | Cloud observability and cost observability (R4/R5) |

The complete entries, trigger conditions and acceptance criteria are in
[ROADMAP](../../ROADMAP.md) (Chinese). All five lines share the same services and infrastructure;
no parallel stack is built just for practice.

## 3. Business Capabilities

- **System and organization**: users, roles, menus, department tree, posts, dictionaries and
  parameters; RBAC and five-level data scope; dashboards, trend statistics and Excel export.
- **Messages and notifications**: in-app messages, announcements, templates, multi-channel delivery
  (in-app/email/DingTalk/SMS), SSE unicast/multicast/broadcast and cluster broadcast, and full-text
  content search.
- **Files and search**: upload, download, preview and classification; three storage implementations
  (Silo / local / OSS); Elasticsearch content search.
- **Approvals and jobs**: Flowable 8 leave approval, approval center and rejection archiving; Quartz
  cluster jobs; backup and restore drills.
- **Monitoring and operations**: login/operation/runtime logs, online sessions and forced logout,
  service and middleware resource checks, and a side-channel operations console.
- **AI workbench**: multi-turn streaming chat, knowledge-base RAG (BM25 + kNN + RRF), governed agent
  tools, an organization/RBAC knowledge graph, a skill library (review/publish/suspend with run-time
  snapshots), a governed MCP client, daily quotas and token observability.
- **Developer CLI**: authorization code + PKCE login, multiple contexts, read-only queries, operational
  write commands, personal access tokens (PAT) and the `iboot api` escape hatch.

Module-level feature details are in [04 Feature Modules](./04-feature-modules.md).

## 4. Technology Choices

### 4.1 Backend

| Technology | Rationale |
|---|---|
| Spring Boot 4.0.3 + Java 25 | The current stable line; virtual threads carry high-concurrency I/O; no fallback to the EOL Boot 3.5 just to accommodate the old ecosystem |
| Spring Security 7 | A mature foundation for OAuth2/OIDC, resource-server signature verification, method-level authorization and RBAC |
| Spring Cloud 2025.1.0 + SCA 2025.1.0.0 | The first SCA version line that supports Boot 4.0.x; Nacos / Sentinel / Seata aligned in one step |
| MyBatis 4 + PageHelper + Druid | Controllable SQL, mature pagination and connection pooling; complex queries are not forced through an ORM |
| Redis + Caffeine | Two-level cache: local hits for low latency, Redis for distributed consistency and Pub/Sub invalidation broadcast |
| Elasticsearch 9 | Content search and knowledge-base `dense_vector` hybrid retrieval reuse the same indexing capability |
| Silo (MinIO-compatible) | S3-compatible, local or cloud; the storage-policy abstraction switches between local disk and OSS |
| Nacos 3.3.0 / Sentinel / Seata | Existing infrastructure for registration/configuration, governance and distributed transactions; Nacos is the single persistence source for rules |
| RocketMQ + producer-side outbox | Business events are bound to local transactions, replayable, with dead letters; a broker outage does not block approvals |
| Kafka 4.4.0 | Log buffering only; it does not share a broker with business events, avoiding a larger failure radius and mixed semantics |
| OPA + SPIRE | Centralized service-to-service authorization decisions + SPIFFE workload identity; local and Compose use the same certificate chain |
| Spring AI 2.0.1 + AgentScope Java 2.0.1 | Java-native AI stack; no M-only pre-release Spring AI Alibaba, and no extra Python service beside the Java services |
| Flowable 8 | The only Flowable version line that supports Boot 4; workflow orchestration no longer builds a custom state machine |

### 4.2 Frontend

| Technology | Rationale |
|---|---|
| Vue 3 + TypeScript + Vite | Composition API, type safety, fast builds and hot updates |
| Element Plus | Complete admin components; tables, forms and dialogs cover the main scenarios |
| Pinia + Vue Router | Lightweight state management and nested routing; route guards carry menu-level permissions |
| vue-i18n + axios | Chinese/English language packs and a unified request wrapper; aligned with the backend `MessageSource` |

The full version matrix and selection details are in [02 Tech Stack](./02-tech-stack.md); version
locks and upgrade constraints are in [ROADMAP §9](../../ROADMAP.md) (Chinese).

## 5. Business and Technical Value

### 5.1 Business Value

- A unified admin platform covering organization, permissions, messages, files, approvals, jobs,
  monitoring and statistics, reducing duplicated build-out.
- RBAC and five-level data scope, login/operation/runtime logs and auditing meet daily management
  and compliance checks.
- Files, messages, approvals and the AI workbench run as independent services, so each capability
  can evolve and scale independently.

### 5.2 Technical Value

- **Verifiable microservice boundaries**: table ownership, the cross-service call inventory,
  table-level read-only contracts and regression scripts jointly constrain split quality.
- **Zero trust on by default**: mTLS, SPIFFE, path-level authorization, OPA, per-service credentials
  and rotation automation, rather than leaving security as a pre-release patch.
- **A closed loop for AI tool governance**: tool allow-lists, second confirmation for writes, auditing
  and deterministic replay; RAG retrieval inherits the user's RBAC and data scope.
- **Observability and SRE on one stack**: metrics, logs, tracing, alerting, SLO/burn-rate and backup drills share one
  Compose environment and do not add another middleware stack.
- **A reproducible engineering loop**: `dev-init.sh` one-command startup, full-stack regression,
  CLI/PAT and OpenSpec change records make "done" evidenced and repeatable.

## 6. Further Reading

- [02 Tech Stack](./02-tech-stack.md) — frontend/backend stack, version compatibility and rationale
- [03 Architecture](./03-architecture.md) — module topology, DDD layers, data flow, permissions and caching
- [04 Feature Modules](./04-feature-modules.md) — business feature list and page entry points
- [05 Quick Start](./05-quick-start.md) — local startup, database initialization and troubleshooting
- [23 Microservice Foundation Guide](./23-microservice-foundation-guide.md) — Nacos, gateway, tracing, Sentinel, Seata, least privilege
- [27 TLS and Zero Trust Guide](./27-tls-zero-trust-guide.md) — certificates, SVID, OPA, rotation and troubleshooting
- [22 AI Workbench Guide](./22-ai-workbench-guide.md) — model configuration, RAG, agents and knowledge graph
- [ROADMAP](../../ROADMAP.md) — the five Native lines, version matrix, risks and decision records (Chinese)
