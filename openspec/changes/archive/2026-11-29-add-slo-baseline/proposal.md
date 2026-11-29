# Proposal

## Why

SRE Native 的分水岭不是采集了多少指标，而是告警和运维动作是否由 SLO 与错误预算驱动。当前 Prometheus/Grafana/Thanos 链路已能抓到全部服务的 `http_server_requests_seconds_*` 指标，告警却仍是 `HighCPUUsage`、`HighErrorRate`、`HighResponseTime` 这类阈值判断：无法回答「这个月的可用性目标是多少」「当前还剩多少错误预算」「延迟是否在目标内」。补齐 SLI/SLO/错误预算，才能让后续的燃烧率告警和 Runbook（R2）有唯一事实来源。

## What Changes

- **SLI 定义**：为 `iboot-gateway` 与 `iboot-system` 各定义两个 SLI——可用性（非 5xx 请求占比）与延迟（耗时 ≤ 1s 的请求占比）；口径排除 `/actuator/**` 自监控流量，避免抓取请求稀释真实业务信号。
- **28 天 SLO 与错误预算**：可用性 99.9%，延迟 99%（等价于 p99 ≤ 1s）；按请求数计算允许的错误/慢请求预算，展示预算剩余比例与消耗速度。
- **录制规则**：新增短窗口（1h/6h/1d）SLI 录制规则，供看板与 R2 的多窗口燃烧率复用；28 天窗口直接查询 Thanos 长存数据（现有 30 天原始保留），不扩大 Prometheus 本地保留。
- **Grafana SLO 看板**：新增一块随监控栈声明式供给的「SLO 概览」看板，展示两个服务的 SLO 达成率、错误预算、请求量、p99 与按服务下钻。
- **低流量可信度标注**：同时展示窗口内请求量；低于阈值时在看板上标注「低流量，SLO 结论仅供参考」，不让少量请求的抖动被当成真实趋势。
- **回归与文档**：新增 SLO 回归检查（录制规则可加载、SLI 序列存在、看板已供给），更新可观测性文档与 ROADMAP 的 R1 状态。
- **非目标**：燃烧率告警、Alertmanager 路由与 Runbook（R2）；Trace-Log 关联（R3）；上云 ARMS/SLS（R4）；新增业务埋点语义；引入新中间件或新数据源。仅补 gateway 的 HTTP 延迟直方图开关，并消除 system 可能存在的同名计时器重复计数。

## Capabilities

### New Capabilities

- `service-level-objectives`: 定义 gateway 与 system 的 SLI 口径、28 天 SLO、错误预算、低流量可信度标注，以及声明式供给的 SLO 看板与可追溯数据来源。

### Modified Capabilities

- 无。现有 `grafana-dashboards` 的供给契约不变，新看板按该契约纳入预置目录。

## Impact

- **监控配置**：`docker/scripts/prometheus/prometheus.yml` 与 `prometheus.docker.yml` 增加录制规则目录；新增 `docker/scripts/prometheus/rules/slo.yml`；`iboot-gateway` 开启 `http.server.requests` 直方图，`iboot-system` 按运行结果消除可能的同名计时器重复计数。
- **看板**：新增 `docker/scripts/grafana/provisioning/dashboards/custom/iboot-slo-dashboard.json`，复用默认 Thanos 数据源与现有 Prometheus 兼容查询。
- **回归与 CI**：新增 `scripts/regress/slo.sh` 并接入 `scripts/regress/regress.sh` 与全栈 CI 任务；PR 阶段不依赖运行中的监控栈。
- **文档**：`docs/11-可观测性设计.md` 增加 SLO 章节；`docs/README.md` 导航按需更新；`ROADMAP.md` §8.2/§8.3 登记 R1 完成并移出未完成路线。
- **依赖与成本**：不新增容器；28 天窗口依赖已在 `observability` profile 中的 Thanos（原始数据保留 30 天）。新环境不足 28 天时看板显示实际可用窗口并标注「窗口未满」，不伪造满窗结论。
- **兼容性**：指标名与现有看板一致（`http_server_requests_seconds_count` / `_bucket`）；若 gateway 的 `uri` 标签形态与 system 不同，只调整查询过滤，不改变 SLO 语义。
