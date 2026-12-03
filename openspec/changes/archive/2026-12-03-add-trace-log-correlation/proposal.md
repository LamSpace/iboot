# Proposal

## Why

日志和链路目前各自可查，但操作者拿到一条 SLO 告警后，仍要手工打开 Grafana、按服务与时间找 trace，再复制 `traceId` 去 Kibana 搜日志。R3 要把这条路径收敛成可点击的关联：从告警进入按应用过滤的 Trace 查询，从 trace 跳到同一请求的日志，从日志再跳回 trace，且不新增任何中间件。

## What Changes

- **Trace → Logs**：Tempo 数据源增加 `tracesToLogsV2`，按 `traceId`/`spanId` 与时间偏移跳转到现有 Elasticsearch 日志索引。
- **Logs → Trace**：Elasticsearch 数据源增加 `traceId` 派生字段，把日志中的 `traceId` 变成指向 Tempo 的内部链接。
- **告警 → Trace**：六条 SLO 燃烧率告警增加 `trace_url` 注解，一跳打开按 `application` 过滤的 Trace 查询入口；入口由声明式 Grafana 看板供给。
- **回归**：新增 Trace-Log 关联回归，验证数据源链接、告警注解和「一次真实请求的 traceId 同时出现在 Tempo 与 ES」；接入 `regress.sh` 与 CI。
- **文档与路线图**：更新可观测性文档、双语 i18n 锁定文件与 ROADMAP R3 状态。
- **非目标**：不改日志格式（`traceId`/`spanId` 已在 MDC 与 JSON 日志中）、不引入 Loki 或第二套追踪后端、不改采样率、不做 Grafana 统一告警、不新增容器。
- **口径说明**：Prometheus 告警本身不携带具体 `traceId`，因此「从告警一次跳到 Trace」定义为打开按告警的 `application` 预过滤的 Trace 查询入口；具体 trace 由操作者在结果中点选，后续「trace → 日志」与「日志 → trace」才是精确关联。

## Capabilities

### New Capabilities

- 无。

### Modified Capabilities

- `distributed-tracing`: 增加 Trace 与日志的双向跳转契约，以及从告警进入按应用过滤的 Trace 查询入口。
- `service-level-objectives`: 六条燃烧率告警增加可追溯的 Trace 查询链接注解。

## Impact

- **Grafana 供给**：`docker/scripts/grafana/provisioning/datasources/tempo.yaml` 增加 `tracesToLogsV2`；`elasticsearch.yaml` 增加 `derivedFields`；新增声明式 Trace-Log 查询看板 JSON。
- **告警规则**：`docker/scripts/prometheus/alerts/slo-alerts.yml` 六条告警增加 `trace_url` 注解。
- **回归与 CI**：新增 `scripts/regress/trace-log.sh` 并接入 `scripts/regress/regress.sh`；CI 全栈回归执行。
- **文档**：`docs/zh/11-可观测性设计.md`、`docs/en/11-observability.md`、`docs/en/i18n-lock.json`、`ROADMAP.md`。
- **依赖与成本**：只改现有 Grafana 数据源与告警注解；不新增容器、不扩大存储、不改服务代码。
- **兼容性**：`traceId`/`spanId` 字段名与现有日志、Tempo 数据源保持一致；Kibana 手工检索路径保留。
