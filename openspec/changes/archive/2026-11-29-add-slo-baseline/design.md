# Design

## Context

现有监控栈已具备 SLO 所需的全部原始数据，缺的是口径与呈现：

- Prometheus `v3.16.0` 每 15s 抓取各服务 `/actuator/prometheus`，本地保留 24h，`rule_files` 当前只加载 `alerts/*.yml`。
- Thanos sidecar/store/query 已随 `observability` profile 部署，原始数据保留 30 天；Grafana 默认数据源是 Thanos，另有显式 Prometheus 数据源。
- `http_server_requests_seconds_count/_bucket` 已带 `application`、`status`、`uri`、`method` 等标签；`iboot-system` 已开启 `http.server.requests` 直方图，`iboot-gateway` 尚未开启。
- 现有告警（`docker/scripts/prometheus/alerts/iboot-alerts.yml`）是阈值型，不读取 SLO。

## Goals / Non-Goals

**Goals:**

- 用一份可复算的 SLI 口径覆盖 gateway 与 system，并让 28 天 SLO 在 Grafana 上可读。
- 短窗口信号以录制规则固化，供 R2 的燃烧率告警直接复用。
- 明确低流量与窗口未满两种「数据不足」状态，避免把噪声当结论。

**Non-Goals:**

- 不新增燃烧率告警、Alertmanager 路由或 Runbook（R2）。
- 不覆盖 gateway/system 之外的服务；其他服务后续按同一口径扩展。
- 不引入 Prometheus 之外的第二套时序库，也不扩大 Prometheus 本地保留。
- 不改写业务埋点语义；仅处理 gateway 直方图开关与 system 可能的重复计时器。

## Decisions

### D1：SLI 用请求比例，不用平均延迟或时间片

可用性 SLI = 非 5xx 请求数 / 总请求数；延迟 SLI = 耗时 ≤ 1s 请求数 / 总请求数。两者都排除 `uri=~".*actuator.*"`。

```promql
# 可用性（窗口 W）
1 - sum by (application) (rate(http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*", status=~"5.."}[W]))
  / sum by (application) (rate(http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*"}[W]))

# 延迟达标率（窗口 W）
sum by (application) (rate(http_server_requests_seconds_bucket{application=~"iboot-(gateway|system)", uri!~".*actuator.*", le="1"}[W]))
  / sum by (application) (rate(http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*"}[W]))
```

选择请求比例而不是平均延迟：平均值掩盖长尾，p99 需要直方图；选择请求加权而不是时间片：实现简单，且与「错误预算 = 允许的错误请求数」直接对应。4xx 计为「好请求」，因为它不是服务端可用性故障。

### D2：SLO 目标与错误预算

- 可用性：28 天 99.9%，允许错误比例 0.1%。
- 延迟：28 天 99% 的请求 ≤ 1s（等价于 p99 ≤ 1s），允许慢请求比例 1%。
- 错误预算剩余比例 = `1 - 实际坏比例 / 允许坏比例`，可为负；同时展示剩余绝对请求数。
- 燃烧率 = `实际坏比例 / 允许坏比例`，1h/6h/1d 三个窗口只展示，不告警。

1s 是初始校准值：现有 `HighResponseTime` 告警在 p95 > 2s 才触发，SLO 更严格；若 28 天真实分布显示不可达，另起变更调整，不在本变更内暗改。

### D3：短窗口用录制规则，28 天用 Thanos

Prometheus 本地只保留 24h，无法直接计算 28 天窗口；Thanos 已保留 30 天原始数据。

- 新增 `docker/scripts/prometheus/rules/slo.yml`，记录 1h/6h/1d 的 `slo:availability:ratio{W}` 与 `slo:latency:ratio{W}`，共 6 条规则。
- 28 天 SLI/预算由 Grafana 直接对 Thanos 的原始计数与直方图做 `increase(...[28d])`，不落录制规则。
- 两个 Prometheus 配置（`prometheus.yml`、`prometheus.docker.yml`）都增加 `rules/*.yml`；本地保留时长保持不变。
- 录制规则在无流量时自然产生 NaN，不伪造 100%；看板显示「无流量」。

```promql
# 示例：1h 可用性
1 - sum by (application) (rate(http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*", status=~"5.."}[1h]))
  / sum by (application) (rate(http_server_requests_seconds_count{application=~"iboot-(gateway|system)", uri!~".*actuator.*"}[1h]))
```

命名固定为 `slo:<sli>:ratio<window>`，R2 直接引用，不再另起一套指标。

### D4：低流量阈值 10,000 请求 / 28 天

在 99.9% 目标下，10,000 个请求约对应 10 个允许错误；低于该量时，单个 5xx 就会让可用性摆动超过 0.1%，SLO 与燃烧率没有统计意义。阈值写进看板与文档，不新增配置项；需要调整时改看板并记入文档。

看板同时展示「数据覆盖天数（约）」：`max(count_over_time(http_server_requests_seconds_count{...}[28d])) * 15 / 86400`，小于 28 时标注「窗口未满」。

### D5：看板结构与数据源

新增 `docker/scripts/grafana/provisioning/dashboards/custom/iboot-slo-dashboard.json`，uid `iboot-slo`，随现有 `iBoot Custom` provider 自动供给。`datasource` 变量只提供 Thanos，避免把 Prometheus 本地 24h 数据误当 28 天窗口；短窗口录制序列同样可从 Thanos 查询。

面板分四段：

1. **SLO 总览**：两个服务各一行，可用性达成率 vs 99.9%、延迟达标率 vs 99%、p99、错误预算剩余、窗口请求量、覆盖天数。
2. **错误预算**：可用性与延迟的预算剩余趋势（基于 1d 录制序列）与 1h/6h/1d 燃烧率，1x 参考线。
3. **流量与可信度**：28 天请求量、低流量标注、窗口未满标注。
4. **口径说明**：Markdown 面板列出指标名、排除条件、窗口、阈值与文档链接，满足「数据来源可追溯」。

所有面板只引用已存在的 Thanos/Prometheus 数据源与 `http_server_requests_seconds_*`、`slo:*` 序列，不引用未部署组件。

### D6：补齐 gateway 直方图，消除 system 重复计时器

- `iboot-gateway` 增加 `management.metrics.distribution.percentiles-histogram.http.server.requests=true` 与 `percentiles=0.95,0.99`；两个服务都增加 `slo.http.server.requests=1s`，因为默认指数桶没有精确的 1s 边界，只有 SLO 桶才能提供 `le="1.0"`。
- `iboot-system` 的 `MonitorFilter` 手工注册了同名 `http.server.requests` Timer，而 Boot 的标准 WebMvc 观测也可能注册同名指标；两者 `uri` 标签不同（原始路径 vs 路径模板），会在 `sum` 中重复计数。实施时先在运行环境确认：
  - 若标准观测已存在，删除 `MonitorFilter` 中的重复 Timer 记录，保留 `api.requests.total` 业务计数；
  - 若标准观测不存在，保留 `MonitorFilter` 作为唯一来源，不改名。
- 该处理只影响指标来源，不改变业务行为；验收时对比现有看板请求量，确认没有无故翻倍。

### D7：回归分两层

- **静态/规则层**：新增 `docker/scripts/prometheus/tests/slo_test.yml`，用 `promtool test rules` 覆盖三种情况——正常流量下可用性/延迟比例、5xx 抬高燃烧率、actuator 流量被排除。
- **运行时层**：新增 `scripts/regress/slo.sh`，查询 Thanos `api/v1/query` 确认两个服务的 `slo:availability:ratio1h`、`slo:latency:ratio1h` 序列存在；设置 `GRAFANA_ADMIN_PASSWORD` 时再查 Grafana API 确认 `iboot-slo` 看板已供给。
- `scripts/regress/regress.sh` 追加该脚本；全栈 CI 已启动 observability profile，可直接执行。PR 阶段不做运行时检查，只保留规则测试可单独执行。

## Risks / Trade-offs

- **gateway 指标标签形态不确定** → 实施时先查一条真实序列；若 `uri` 缺失或值不是路径，改用 gateway 的 `routeId` 或 `http_server_requests_seconds_count` 的可用标签过滤，SLO 语义不变。
- **system 同名 Timer 重复计数** → D6 的确认与条件修复；若暂不修复，比例不受影响，但请求量与低流量阈值需按实际观测值重新标定，并在文档写明。
- **1s 延迟目标可能过严** → 先按 1s 上线，28 天后用真实 p99 分布评估；低流量与窗口未满标注避免误判。
- **长连接拉高 p99** → 当前口径包含 SSE 等长连接请求，长连接会显著抬高 p99；先用低流量标注与初值说明兜底，28 天后决定是否排除流式路由或调整阈值，不在本变更内临时改口径。
- **Thanos 只有 30 天原始保留** → 28 天窗口可用，但新环境前 28 天显示「窗口未满」；不通过扩大 Prometheus 保留来掩盖。
- **24h 本地保留与 1d 录制窗口的边界** → Prometheus 按 2h 块保留，通常略多于 24h；1d 规则在极边缘可能轻微低估，接受该误差并在文档说明。
- **28 天原始序列查询成本** → 只覆盖两个服务并排除 actuator；28 天面板用 instant 查询，趋势面板用 1d 录制序列，避免大范围 rate。

## Migration Plan

1. 添加录制规则与规则测试，修改两个 Prometheus 配置的 `rule_files`；通过 `/-/reload` 热加载（已启用 lifecycle）或重启 Prometheus。
2. 添加 Grafana 看板，等待 provider 自动加载（30s）。
3. 产生登录与少量业务流量，确认录制序列与看板有数据；执行 `promtool test rules` 与 `slo.sh`。
4. 回滚：移除规则文件、`rule_files` 中的 `rules/*.yml`、看板 JSON，热加载 Prometheus；无数据迁移。

## Open Questions

- 28 天后是否调整 1s 延迟阈值，取决于真实 p99 分布；调整走独立变更，不影响本次口径与看板结构。
