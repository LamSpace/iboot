# Tasks

## 1. 数据源双向链接

- [x] 1.1 在 `docker/scripts/grafana/provisioning/datasources/tempo.yaml` 增加 `tracesToLogsV2`，目标为 `iboot-elasticsearch`，使用 `$${__span.traceId}` 自定义查询与 ±5m 时间偏移。验证：重启 Grafana 后 `/api/datasources/uid/tempo` 返回该配置，且原始 YAML 保留双 `$`。
- [x] 1.2 在 `elasticsearch.yaml` 增加 `dataLinks`（`datasourceUid: tempo`、`field` 为实际 trace 字段、`url: '$${__value.raw}'`）。实施前先查一条真实日志确认字段名是 `traceId` 还是 `trace_id`/嵌套字段。验证：`/api/datasources/uid/iboot-elasticsearch` 返回 `dataLinks`；日志面板中的 traceId 可点击并打开 Tempo。
- [x] 1.3 确认两个数据源仍能正常查询：Tempo 能按 traceId 查到链路，ES 能按 `app` 查到日志；链路与日志后端不可用时分别给出明确错误。验证：本地查询各一次成功；停止 Tempo 或 ES 后 Grafana 面板显示错误而非空白。

## 2. Trace-Log 看板与告警入口

- [x] 2.1 新增 `docker/scripts/grafana/provisioning/dashboards/custom/iboot-trace-log-dashboard.json`，uid `iboot-trace-log`，含 `service` 变量、Tempo TraceQL 面板与 ES 日志面板。验证：重启 Grafana 后 `/api/dashboards/uid/iboot-trace-log` 返回 200；使用 `var-service=iboot-gateway` 打开时 Tempo 面板按服务过滤、日志面板按 `app` 过滤。
- [x] 2.2 在 `docker/scripts/prometheus/alerts/slo-alerts.yml` 六条告警中增加 `trace_url`，指向 `iboot-trace-log` 并用 `{{ $labels.application }}` 预填 `service`。验证：`promtool check rules` 通过；Prometheus `/api/v1/rules` 中六条告警的 `trace_url` 非空且包含 `var-service=`。
- [x] 2.3 在 `docs/zh/31-SLO 燃烧率告警与 Runbook.md` 与英文版的通用闭环中加入「从告警打开 Trace 查询 → 选择 trace → 查看日志」步骤，并说明入口按应用过滤。验证：两处步骤与 `trace_url` 实际行为一致，i18n 结构检查通过。

## 3. 回归与持续集成

- [x] 3.1 新增 `scripts/regress/trace-log.sh`：静态检查两个数据源链接、看板 JSON 与六条告警的 `trace_url`；运行时从网关响应头取 `X-Trace-Id`，分别查询 Tempo 与 ES 并断言同一 traceId 存在。验证：日志链路开启时全部通过；关闭日志链路时失败并提示启用 Kafka/Logstash，而不是静默跳过。
- [x] 3.2 把 `trace-log.sh` 接入 `scripts/regress/regress.sh`，并在 CI 全栈回归中执行。验证：本地按 `regress.sh` 的调用顺序执行成功；负向场景（缺失 `trace_url` 或 ES 日志为空）给出明确失败项。

## 4. 文档与路线图

- [x] 4.1 更新 `docs/zh/11-可观测性设计.md` 与 `docs/en/11-observability.md` 的 Tracing 章节：补充 Trace↔Logs 双向链接、`iboot-trace-log` 看板、`trace_url`、双 `$` provisioning 约束与「告警入口按应用过滤」口径。验证：两份文档的链接、uid、字段名与配置逐一对应。
- [x] 4.2 更新 `docs/en/i18n-lock.json` 哈希，并运行 `bash scripts/check-docs-i18n.sh --final`。验证：检查通过，无结构、链接或数字 token 差异。
- [x] 4.3 更新 `ROADMAP.md`：§8.2 增加 R3 完成行，§8.3 移除 R3，§2 成熟度改为 Trace-Log 关联已完成；登记本地 Grafana 地址与上云替换的触发条件。验证：ROADMAP 不再把 R3 列为未完成，链接指向 docs/zh/11。

## 5. 集成验收

- [x] 5.1 本地端到端：以日志链路启动环境，发一次请求取 `X-Trace-Id`；从 SLO 告警的 `trace_url` 打开按应用过滤的 Trace 查询，选中 trace 后跳到同一请求的 ES 日志，再从日志 traceId 跳回 Tempo。验证：同一 traceId 在 Tempo 与 ES 均可查到，两个方向跳转各一次成功。
- [x] 5.2 回滚演练：移除 `trace_url`、Tempo/ES 链接配置与看板 JSON，重启 Grafana 并热加载 Prometheus；确认既有 Tempo 查询、Kibana 检索、SLO 看板与其他告警不受影响。验证：Grafana 数据源与看板仍可查询，Prometheus 其他规则组健康。
- [x] 5.3 交付门禁：`openspec validate add-trace-log-correlation --strict`、`promtool check/test`、`bash scripts/regress/trace-log.sh`、`bash scripts/regress/slo.sh`、`bash scripts/check-docs-i18n.sh --final`、`git diff --check`。验证：全部通过；`git status` 不含证书、令牌或运行期生成物。

## Workflow follow-up

- 评审通过后归档变更，确认 `distributed-tracing` 与 `service-level-objectives` 主 spec 吸收新增契约。
- 上云后把告警 `trace_url` 的本地 Grafana 地址替换为云上域名（触发条件：Cloud Native C3/C4 提供公网 HTTPS）。
