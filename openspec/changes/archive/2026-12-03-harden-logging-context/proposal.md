# Proposal

## Why

验证 Trace-Log 关联时发现集中日志里的每条 JSON 都带有 `KAFKA_SASL_PASSWORD` 与 `KAFKA_TRUSTSTORE_PASSWORD`。根因是 `logback-spring.xml` 用 `springProperty scope="context"` 注册了 Kafka 连接参数，而 `LogstashEncoder` 默认把整个 logger context 序列化；凭据经 Kafka、Logstash 进入 Elasticsearch，任何能看日志的人都拿到了生产者凭据。这违反最小暴露原则，必须在继续扩大日志可读面之前修掉并清理存量。

## What Changes

- **停止源头泄漏**：三份 `logback-spring.xml`（kernel / gateway / ops）的 `LogstashEncoder` 关闭 context 序列化，只保留显式 `app` 字段与 `traceId`/`spanId` MDC；不再输出 `KAFKA_*`、`LOG_HOME` 等环境/配置字段。
- **历史日志清理**：新增 `scripts/log-sanitize.sh`，默认 dry-run 统计含敏感 context 字段的文档；`--apply` 用 `_update_by_query` 从 `iboot-logs-*` 删除已知字段，不删除文档、不影响 `message`/`traceId`/`app`，可重复执行。
- **凭据轮换与旧缓冲**：Runbook 明确轮换被泄漏的 Kafka 日志账号口令、重启生产者与 broker 的步骤；说明 Kafka 24h 保留窗口与可选的 topic 清理方式。
- **回归**：新增静态检查（三份 logback 配置都有 `includeContext=false`）与运行时检查（用 sentinel context 值产生日志，确认 Kafka/ES 中不存在该值，且 `traceId`、`app`、`message` 保留）。
- **文档与路线图**：更新可观测性文档的日志字段契约、新增安全清理 Runbook 入口，并在 ROADMAP 风险登记中登记凭据泄漏与清理状态。
- **非目标**：不改变日志级别、消息内容或保留周期；不删除整个日志索引；不改业务内容索引；不自动轮换生产环境凭据（生产轮换由 Runbook 人工执行）。

## Capabilities

### New Capabilities

- `log-sanitization`: 定义结构化日志的字段最小化契约、历史敏感字段清理流程、泄漏凭据轮换与日志安全回归。

### Modified Capabilities

- 无。

## Impact

- **日志配置**：`iboot-kernel/src/main/resources/logback-spring.xml`、`iboot-gateway/src/main/resources/logback-spring.xml`、`iboot-ops/src/main/resources/logback-spring.xml`。
- **脚本**：新增 `scripts/log-sanitize.sh`；新增/扩展回归检查并接入 `scripts/regress/regress.sh` 与 CI。
- **运维**：本地 `.env` 中的 `KAFKA_LOG_PASSWORD` 轮换与 Kafka/后端重启；历史 ES 文档清理；Kafka 旧消息按保留期或手工清理。
- **文档**：`docs/zh/11-可观测性设计.md`、`docs/en/11-observability.md`、新增中英清理 Runbook、`docs/en/i18n-lock.json`、`ROADMAP.md`。
- **兼容性**：`app`、`message`、`level`、`traceId`、`spanId` 与既有日志查询保持不变；仅移除未登记的 context 字段。新日志不再包含 `KAFKA_*`，依赖这些字段的查询（如有）本就不应存在。
