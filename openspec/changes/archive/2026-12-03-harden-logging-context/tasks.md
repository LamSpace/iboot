# Tasks

## 1. 日志配置与字段白名单

- [x] 1.1 修改 `iboot-kernel`、`iboot-gateway`、`iboot-ops` 三份 `logback-spring.xml` 的 `LogstashEncoder`：设置 `includeContext=false`、`includeMdc=true`，并只放行 `traceId`/`spanId` 两个 MDC 键。验证：重新构建并重启后，新日志 JSON 不再含 `KAFKA_*`/`LOG_HOME` 字段，`app`、`message`、`traceId`、`spanId` 仍存在。
- [x] 1.2 为三份配置增加静态断言（纳入 `log-hygiene.sh`）：`includeContext=false` 且 MDC 白名单只含 `traceId`/`spanId`。验证：任一文件缺失或白名单被放宽时检查失败并指出文件。

## 2. 历史日志清理

- [x] 2.1 新增 `scripts/log-sanitize.sh`：默认 dry-run 统计 11 个 context 字段的匹配文档数；`--apply` 用 `_update_by_query` 删除字段，要求 `ELASTIC_PASSWORD`，支持 `--index`。验证：dry-run 不修改数据；apply 后字段 `_count` 为 0，`message`/`traceId`/`app` 保留。
- [x] 2.2 在已清理索引上重复执行，确认匹配数为 0 且不报错；记录一次清理前后的文档数与字段数。验证：第二次 apply 输出 0 修改，索引文档总数不变。

## 3. 凭据轮换与旧缓冲

- [x] 3.1 轮换 `.env` 中的 `KAFKA_LOG_PASSWORD`，重建 Kafka 容器并重启后端；验证旧口令连接失败、新口令生产者正常写入 `iboot-logs`。验证：用旧/新口令各执行一次生产或消费探针，结果符合预期，业务日志继续落库。
- [x] 3.2 按设计处理 Kafka 旧消息：本地等待 24h 保留期，或在 Runbook 指导下删除并重建 `iboot-logs`；确认旧消息不再可读。验证：清理后消费者从最早 offset 读取不到含 `KAFKA_SASL_PASSWORD` 的旧消息，或记录保留期到期时间。

## 4. 运行时回归与持续集成

- [x] 4.1 新增 `scripts/regress/log-hygiene.sh`：静态检查三份配置，运行时登录发请求并用 traceId 查询 ES，断言 `traceId` 命中且 `KAFKA_SASL_PASSWORD:*` 为 0。验证：修复并清理后全部通过；未清理历史文档时失败并提示先执行 `log-sanitize.sh --apply`。
- [x] 4.2 接入 `scripts/regress/regress.sh` 与 CI 全栈回归；制造负向场景（配置恢复 `includeContext=true` 或保留旧文档）确认失败项明确。验证：正向通过；两个负向场景各得到明确失败且 exit=1。

## 5. 文档、路线图与集成验收

- [x] 5.1 更新 `docs/zh/11` 与 `docs/en/11` 的日志章节，登记 JSON 字段白名单与「不得输出 context」约束；新增中英 Runbook 32（清理、轮换、旧缓冲、验证）。验证：两份文档字段列表与三份配置一致，Runbook 命令可按步骤执行。
- [x] 5.2 更新 `docs/en/i18n-lock.json` 并运行 `bash scripts/check-docs-i18n.sh --final`。验证：结构、链接、数字 token 与哈希全部通过。
- [x] 5.3 更新 `ROADMAP.md`：§8.2 增加日志字段最小化与清理条目，§10 风险登记增加「日志 context 泄漏凭据」及处置，必要时更新 §2 成熟度。验证：ROADMAP 链接到 docs/zh/11 与 Runbook 32，风险有明确缓解措施。
- [x] 5.4 集成验收：确认新日志无 context 字段、历史字段清理为 0、Trace-Log 关联仍可用、轮换后日志投递正常。验证：`log-hygiene.sh`、`trace-log.sh`、`slo.sh` 全部通过；Grafana 日志面板不再显示 `KAFKA_*` 字段。
- [x] 5.5 回滚演练：恢复旧 logback 配置并重启，确认凭据字段重新出现（证明检查有效）；恢复修复配置并重启，确认字段再次消失。验证：两次探针结果与预期一致；历史清理不提供恢复，已在 Runbook 说明。
- [x] 5.6 交付门禁：`openspec validate harden-logging-context --strict`、`bash scripts/regress/log-hygiene.sh`、`bash scripts/regress/trace-log.sh`、`bash scripts/regress/slo.sh`、`bash scripts/check-docs-i18n.sh --final`、`git diff --check`。验证：全部通过；`git status` 不含 `.env`、证书或运行期生成物。

## Workflow follow-up

- 评审通过后归档变更，确认 `log-sanitization` 主 spec 吸收字段最小化、历史清理、轮换与回归契约。
- 生产环境按 Runbook 32 执行同样的清理与轮换；本变更不自动处理生产凭据。
