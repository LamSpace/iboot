# Spike Report Index

> Language: [English](./README.md) · [中文](../../zh/spike/README.md)

This directory keeps Spike reports from archived changes. They are historical evidence for selection and
gate decisions, not current operating guides. Current versions and configuration are defined by
`docs/zh/02-技术栈.md` and `docs/zh/23-微服务底座操作指南.md` (Chinese).

The 2026-11-06 cleanup deleted the executable Spike projects (`spike/`, temporary test classes and
verification branches) and kept only the reports. To reproduce, first locate the historical commit with
`git log --all -- spike/`, then retrieve the corresponding directory; each report's "reproduction steps"
still keep the original commands.

## Report Inventory

| Report | Related archived change | Conclusion | Code disposition |
|---|---|---|---|
| [AI 1.1 Spike Report](./ai-1.1-spike-report.md) | `2026-10-25-ai-1-1-spike` | Go (with conditions): Spring AI 2.0.1 + Bailian qwen3.8-flash work on Boot 4.0.3 / JDK 25 | Temporary project outside the repository, deleted |
| [AI 1.3 Spike Report](./ai-1.3-spike-report.md) | `2026-10-28-add-agent-orchestration` | Go (with conditions): AgentScope 2.0.1 works; `@Tool` is forbidden, and write confirmation must be built in-house | Temporary verification classes, deleted |
| [Flowable 8 Spike Report](./flowable-8-spike-report.md) | `2026-10-21-flowable-workflow-spike` | Go (with conditions): Flowable 8.0.0 runs on the existing stack; four hard gates passed | One-off verification branch, deleted |
| [Knowledge Graph 1.4 Report](./graph-1.4-report.md) | `2026-10-28-add-knowledge-graph` | Neo4j 5.26.29-community + driver 6.0.2 work; enabled on demand | No standalone code |
| [Phase 2.0 Gate Spike Report](./microservice-2-0-spike-report.md) | `2026-10-31-add-microservice-foundation` | Go: Spring Cloud Alibaba 2025.1.0.0 / Nacos 3.1.1 / Sentinel and cross-service TraceID all pass | gate-a / gate-b under `spike/`, deleted |
| [Seata 2.5.0 Compatibility Spike Report](./seata-2.5-spike-report.md) | `2026-11-10-add-seata-at-leave-quota` | Go: Seata 2.5.0 AT works on Boot 4 / JDK 25; Druid auto-proxying and undo_log rollback verified | Merged into `iboot-system` / `iboot-workflow` |
| [Seata TCC Spike Report](./seata-tcc-spike-report.md) | `2026-11-10-add-seata-tcc-quota-transfer` | Go: non-proxied data source, TCC over HTTP, coordinator callbacks and single-TCC-branch rollback all pass | Merged into `iboot-system` / `iboot-workflow` |
| [ShardingSphere-JDBC 5.5.3 + Spring Boot 4 Compatibility Spike Report](./sharding-boot4-report.md) | `spike-sharding-boot4` | Go (with conditions): JDBC 5.5.3 works on Boot 4 / JDK 25; add 6 modules explicitly, and `HASH_MOD` is not valid for explicit `tables` | Temporary project `spike/sharding-boot4/`, deleted after verification |
| [Agent Graph Runtime Spike Report](./agent-graph-runtime-report.md) | `spike-agent-graph-runtime` | Go (with conditions): AgentScope 2.0.1 has no graph API; the lightweight executor passes pause/resume/retry/replay, and existing confirm does not resume the graph | Temporary test-scope prototype, deleted |
| [TLS and Zero Trust Spike Report](./tls-zero-trust-spike-report.md) | — (B0 preliminary research; later change `add-edge-tls`) | Conditional Go: L1 works; Nacos needs a `file:` path and `JAVA_TOOL_OPTIONS`; RocketMQ encrypts but does not authenticate or enforce; Seata has no native TLS | Temporary CA, containers and scripts deleted |
| [GraalVM Gateway Native Spike Report](./graalvm-gateway-spike-report.md) | `spike-graalvm-gateway-native` | Conditional: the native binary starts; the standard build is blocked by GraalVM 25 metadata defects, and the Sentinel / Nacos `lb://` / Kafka gates fail, so native is not promoted | `scripts/native-gateway.sh`, the `iboot-gateway` native profile and hints |

## Usage Conventions

- Version numbers in the reports are facts at execution time; do not upgrade or downgrade dependencies based on them.
- The "reproduction steps" are historical records; paths and ports may have changed with the service split.
- New Spike reports continue to go in this directory and are registered in the table above with their related change and code disposition.
