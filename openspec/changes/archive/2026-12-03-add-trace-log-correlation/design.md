# Design

## Context

R2 之后已有的链路：

- 应用经 `spring-boot-starter-opentelemetry` 将 span 上报 Tempo；Grafana `Tempo` 数据源 uid 为 `tempo`，只配置了服务图与 Prometheus 关联，没有 `tracesToLogsV2`。
- 日志经 logback `LogstashEncoder` 投递 Kafka，再由 Logstash 写入 `iboot-logs-*`；Grafana `Elasticsearch` 数据源 uid 为 `iboot-elasticsearch`，没有 `dataLinks`。
- `logback-spring.xml` 的 pattern 已带 `%X{traceId:-},%X{spanId:-}`，`LogstashEncoder` 默认把 MDC 写为根字段；`distributed-tracing` 主 spec 已要求日志包含追踪标识。
- 六条 SLO 告警已有 `runbook_url`，但没有 Trace 入口；Prometheus 告警不携带具体 `traceId`。
- Grafana 版本 `13.2.6`，使用声明式 provisioning；Tempo、ES 两个数据源都已在同一 Grafana 中供给。

## Goals / Non-Goals

**Goals:**

- 在 Grafana 内完成 Trace→Logs、Logs→Trace 的双向跳转，全部复用现有 Tempo/ES。
- 从 SLO 告警一跳进入按 `application` 过滤的 Trace 查询入口。
- 用回归脚本验证数据源链接与真实请求的 traceId 同时出现在 Tempo 和 ES。
- 文档与 ROADMAP 同步登记 R3。

**Non-Goals:**

- 不引入 Loki、第二套追踪后端或新的日志聚合组件。
- 不改变日志格式、采样率、OTLP 上报方式或业务代码。
- 不做 Grafana 统一告警；告警源仍是 Prometheus/Alertmanager。
- 不实现从具体告警实例自动定位到某一条 trace（Prometheus 告警没有 traceId）。

## Decisions

### D1：Trace→Logs 用 Tempo `tracesToLogsV2`

在 `tempo.yaml` 增加：

```yaml
jsonData:
  tracesToLogsV2:
    datasourceUid: iboot-elasticsearch
    spanStartTimeShift: '-5m'
    spanEndTimeShift: '5m'
    filterByTraceID: false
    filterBySpanID: false
    customQuery: true
    query: 'traceId:"$${__span.traceId}"'
```

选择 ES 作为目标而不是 Loki/Kibana：ES 已是现有日志后端；`tracesToLogsV2` 支持 Elasticsearch。使用自定义 Lucene 查询而不是依赖 `tags` 映射，是因为 ES 字段名（`traceId`）由 logback encoder 决定，直接写字段更可控。

**关键约束**：provisioning 会把 `${...}` 当作环境变量展开，Tempo 变量必须写成 `$${__span.traceId}`，否则会被替换为空字符串。设计文档与实现都保留双 `$`。

### D2：Logs→Trace 用 Elasticsearch `dataLinks`

在 `elasticsearch.yaml` 增加：

```yaml
jsonData:
  dataLinks:
    - datasourceUid: tempo
      field: traceId
      url: '$${__value.raw}'
      urlDisplayLabel: 'View trace'
```

Grafana 的 Elasticsearch 数据源使用 `dataLinks`（不是 Loki 的 `derivedFields`），`field` 必须是 ES 文档中的实际字段名，`datasourceUid` 指向 Tempo，`url` 用 `$${__value.raw}` 把日志中的 traceId 传给 Tempo。实施时先在 ES 中确认一条真实日志的字段名是 `traceId` 还是 `trace_id`/嵌套 `mdc.traceId`，按实际字段调整 `field`，不改变 spec 的关联语义。

### D3：告警→Trace 用声明式 Trace-Log 看板

新增 `docker/scripts/grafana/provisioning/dashboards/custom/iboot-trace-log-dashboard.json`，uid `iboot-trace-log`：

- `service` 变量来自 Prometheus 的 `label_values(http_server_requests_seconds_count, application)`。
- Tempo 面板使用 TraceQL `{ resource.service.name = "${service}" }` 展示最近 trace；点选 trace 后进入 Grafana trace 视图。
- ES 日志面板按 `app:"${service}"` 查询；日志行的 `traceId` 通过 D2 的 `dataLinks` 跳回 trace。
- 看板顶部说明「从告警进入时 `service` 由告警的 `application` 预填」。

不从告警直接拼 Grafana Explore URL：Explore URL 的 JSON 编码脆弱、难测试，且无法在 provisioning 中复用。声明式看板可用同一个 uid 被告警注解、文档和回归共同引用。

### D4：六条 SLO 告警增加 `trace_url`

在 `slo-alerts.yml` 的六条告警注解中增加：

```yaml
trace_url: "https://localhost:3000/d/iboot-trace-log?orgId=1&var-service={{ $labels.application }}&from=now-1h&to=now"
```

- `$labels.application` 由 Prometheus 告警模板展开，保证按应用过滤。
- 本地 Grafana 地址固定为 `https://localhost:3000`；上云后由 Cloud Native 的域名替换，不在本变更引入环境变量间接层。
- 告警本身没有 traceId，因此 `trace_url` 指向 Trace 查询入口而不是某条 trace；这一点写进 spec 与 Runbook，避免误解。

### D5：回归分静态与真实请求两层

新增 `scripts/regress/trace-log.sh`：

1. **静态**：解析两个数据源 YAML，断言 Tempo 有 `tracesToLogsV2.datasourceUid == iboot-elasticsearch` 且 query 含 `$${__span.traceId}`；ES 有 `dataLinks` 指向 `tempo` 且 `field` 为实际 trace 字段；看板 JSON 可解析且 uid 为 `iboot-trace-log`；六条告警规则都有非空 `trace_url`。
2. **真实请求**：经网关发一次请求，从响应头 `X-Trace-Id` 取 traceId；查询 Tempo API 确认 trace 存在；查询 ES `iboot-logs-*` 确认同一 traceId 的日志存在；失败时分别输出 Tempo/ES 的查询结果与日志链路开关状态。
3. 接入 `scripts/regress/regress.sh`；CI 全栈回归默认启用日志链路，因此会执行真实请求部分。

本地若以 `IBOOT_LOGGING_KAFKA_ENABLED=false` 启动，ES 没有日志，脚本会明确失败并提示重新以日志链路启动，而不是静默跳过。

### D6：文档与路线图

- `docs/zh/11` 与 `docs/en/11` 的 Tracing 章节补充双向链接、`trace_url` 与看板 uid；说明双 `$` 的 provisioning 约束。
- `docs/zh/31` Runbook 的通用闭环增加「从告警打开 Trace 查询」步骤。
- `ROADMAP.md` §8.2 增加 R3 完成行，§8.3 移除 R3，§2 成熟度更新为「Trace-Log 关联已完成」。
- 更新 `docs/en/i18n-lock.json` 哈希。

## Risks / Trade-offs

- **ES 实际字段名与预期不一致** → 实施时先查一条真实日志；必要时把 `field` 调整为 `trace_id` 或 `mdc.traceId`，spec 语义不变。
- **provisioning 的 `$` 展开吞掉 Tempo 变量** → 所有 Grafana 内部变量使用 `$${...}`，回归断言原始 YAML 含双 `$`。
- **日志链路关闭时无法验证真实关联** → 回归明确失败并提示启用 Kafka/Logstash；不把「没有日志」当成通过。
- **本地 Grafana 地址写死在告警注解** → 当前只覆盖本地开发；上云时由 Cloud Native 变更统一替换，登记为后续触发条件。
- **Trace 查询结果不等于某条具体 trace** → 在 spec、Runbook 与看板说明中明确「入口按应用过滤，trace 由操作者点选」；不伪造 traceId。
- **看板变量依赖 Prometheus 序列** → 与现有 SLO 看板相同，使用已上报的 `http_server_requests_seconds_count`；无流量时变量为空是预期。

## Migration Plan

1. 更新两个数据源 provisioning YAML 与新增看板 JSON；重启 Grafana，确认数据源与看板加载。
2. 给六条 SLO 告警增加 `trace_url`，`amtool`/`promtool` 校验并热加载 Prometheus。
3. 以日志链路启动本地环境，发一次请求取 `X-Trace-Id`，验证 Tempo↔ES 双向跳转与 `trace_url`。
4. 执行 `scripts/regress/trace-log.sh` 与全量回归；更新文档、i18n 锁定文件与 ROADMAP。
5. 回滚：移除 `trace_url` 注解、Tempo/ES 链接配置与看板 JSON，重启 Grafana 与热加载 Prometheus；既有 Tempo 查询、Kibana 检索与 SLO 看板不受影响。
