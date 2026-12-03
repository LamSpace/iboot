# 31-SLO 燃烧率告警与 Runbook

> 语言：[中文](<./31-SLO 燃烧率告警与 Runbook.md>) · [English](../en/31-slo-burn-rate-alerts-runbook.md)

> 适用对象：`iboot-gateway` 与 `iboot-system` 的可用性/延迟 SLO。告警规则见
> [slo-alerts.yml](../../docker/scripts/prometheus/alerts/slo-alerts.yml)，口径与看板见
> [11-可观测性设计](./11-可观测性设计.md#slo-基线)。

## 1. 告警总表

| 告警 | SLI | 档位 | 长窗口 | 短窗口 | 阈值 | severity | 动作 |
|---|---|---|---|---|---|---|---|
| `SloAvailabilityFastBurn` | 可用性 | 快速 | 1h | 5m | 14.4x | critical | 立即处置 |
| `SloAvailabilityMediumBurn` | 可用性 | 中速 | 6h | 30m | 6x | warning | 当班处置 |
| `SloAvailabilitySlowBurn` | 可用性 | 慢速 | 1d | 6h | 1x | warning | 排期处置 |
| `SloLatencyFastBurn` | 延迟 | 快速 | 1h | 5m | 14.4x | critical | 立即处置 |
| `SloLatencyMediumBurn` | 延迟 | 中速 | 6h | 30m | 6x | warning | 当班处置 |
| `SloLatencySlowBurn` | 延迟 | 慢速 | 1d | 6h | 1x | warning | 排期处置 |

## 2. 判据与计算

### 2.1 错误预算与燃烧率

- 可用性 SLO 99.9%，允许坏比例 `0.001`；延迟 SLO 99%，允许坏比例 `0.01`。
- 燃烧率 = 实际坏比例 / 允许坏比例；`14.4x` 约 2 天耗尽 28 天预算，`6x` 约 4.7 天，`1x` 为可持续速度。
- 每条告警都同时检查长、短两个窗口，只有两者都超阈值才触发。

```promql
rate(坏请求[窗口]) / rate(总请求[窗口]) / 允许坏比例
```

### 2.2 双窗口与低流量护栏

- 长窗口平滑噪声，短窗口确认错误正在发生；单窗口尖峰不会单独触发告警。
- 长窗口内业务请求数必须达到 `1000`；低于该量时单个 5xx 就能把燃烧率放大到无统计意义，告警被抑制。
- 无流量时录制序列为空或 NaN，告警不会触发。

### 2.3 为什么最长窗口是 1d

本地 Prometheus 只保留 `24h`，`3d` 窗口只能用最近 24h 样本外推，不是真实窗口。因此慢速档使用 `1d + 6h`；
当 Prometheus 保留达到 `3d` 或引入可评估 3d 的规则运行时，再另起变更补 3d，不通过扩大本地保留来伪算。

## 3. 通用处置闭环

1. 在 Alertmanager 确认告警的 `severity`、`team="sre"`、`application` 与 `slo` 标签。
2. 打开 Grafana `iBoot SLO 概览`，确认达成率、预算剩余与燃烧率趋势，排除压测与低流量。
3. 点击告警的 `trace_url` 打开按 `application` 过滤的 Trace 查询，选中 trace 后跳到同一请求的日志，再按 `traceId` 回到 trace。
4. 按应用与 SLI 定位：先看 5xx 状态码分布或慢请求分布，再看日志、Trace 与最近发布。
5. 执行最小缓解动作：回滚、重启异常实例、限流/熔断、扩容或降级。
6. 确认燃烧率回落到阈值内、告警变为 inactive，并观察一个短窗口无复发。
7. 记录故障时间线、根因、预算消耗与后续改进项。

## 4. 告警处置

### SloAvailabilityFastBurn

- 含义：过去 1h 与 5m 的可用性燃烧率都超过 14.4x，错误预算正在快速消耗。
- 先确认：长窗口请求数达到 1000；5xx 是真实业务请求，不是压测、健康检查或低流量抖动。
- 定位：gateway 先看下游路由与实例；system 先看 ERROR 日志、数据库连接与最近发布；区分 502/503/504 与 500。
- 缓解：回滚最近发布、重启异常实例、对故障下游限流或熔断；必要时扩容。
- 恢复：5xx 回落到预算内，告警 inactive，观察 30 分钟无复发。

### SloAvailabilityMediumBurn

- 含义：过去 6h 与 30m 的可用性燃烧率都超过 6x，预算在数天内会耗尽。
- 先确认：错误是否集中在某个路由、实例或时间段；排除偶发低流量窗口。
- 定位：对照网关路由与下游服务日志，检查连接池、依赖超时与重试放大。
- 缓解：修复持续错误源，调整超时/重试/熔断，必要时扩容或摘除异常实例。
- 恢复：6h 与 30m 燃烧率都回落到 6x 以下，告警关闭并记录预算消耗。

### SloAvailabilitySlowBurn

- 含义：过去 1d 与 6h 的可用性燃烧率都超过 1x，预算消耗速度已高于可持续水平。
- 先确认：是否由长期小比例错误累积造成，而非单次尖峰；检查每日错误分布。
- 定位：按路由、状态码与实例聚合长期 5xx，找出稳定复现的错误路径。
- 缓解：排期修复长期错误源；在不影响主流程的前提下增加重试或降级。
- 恢复：1d 与 6h 燃烧率都回落到 1x 以下，告警关闭并纳入改进计划。

### SloLatencyFastBurn

- 含义：过去 1h 与 5m 的延迟燃烧率都超过 14.4x，慢请求预算正在快速消耗。
- 先确认：请求量达到 1000；慢请求是真实业务请求，不是 SSE 长连接或压测。
- 定位：检查数据库慢查询、GC、线程池/虚拟线程阻塞、下游超时与网关排队。
- 缓解：回滚最近发布、扩容、限流、为慢依赖增加超时或降级。
- 恢复：慢请求比例回落到预算内，告警 inactive，观察 30 分钟无复发。

### SloLatencyMediumBurn

- 含义：过去 6h 与 30m 的延迟燃烧率都超过 6x，慢请求预算持续消耗。
- 先确认：延迟是否集中在某个接口、实例或依赖；区分持续慢与偶发尾延迟。
- 定位：看 p99 与 `le="1.0"` 桶的变化，结合 Trace 定位慢 span。
- 缓解：优化慢查询、调整连接池与超时、扩容或摘除异常实例。
- 恢复：6h 与 30m 燃烧率都回落到 6x 以下，告警关闭并记录改进项。

### SloLatencySlowBurn

- 含义：过去 1d 与 6h 的延迟燃烧率都超过 1x，慢请求预算消耗已高于可持续水平。
- 先确认：是否由长期尾延迟累积造成；检查 1s 阈值附近请求的分布。
- 定位：按接口与依赖聚合慢请求，找出稳定超过 1s 的路径。
- 缓解：排期优化慢路径；评估是否调整 1s 阈值或排除流式路由。
- 恢复：1d 与 6h 燃烧率都回落到 1x 以下，告警关闭并纳入改进计划。

## 5. 本地模拟与验收

### 5.1 产生流量

```bash
source scripts/regress/lib.sh
reg_login
for i in $(seq 1 1500); do reg_status /api/user/list >/dev/null; done
```

### 5.2 制造错误尖峰

```bash
# 宿主机开发：按 pid 文件停止 system（Docker 全量模式改用 docker stop iboot-system）
kill "$(cat logs/iboot-system.pid)"
for i in $(seq 1 1500); do reg_status /api/user/list >/dev/null; done
```

### 5.3 确认恢复

```bash
# 宿主机开发：重新拉起缺失服务（Docker 全量模式改用 docker start iboot-system）
bash scripts/dev-init.sh --skip-init
for i in $(seq 1 300); do reg_status /api/user/list >/dev/null; done
```

查看告警状态：

```bash
curl -s --cacert docker/certs/ca/rootCA.pem https://localhost:9090/api/v1/alerts | jq '.data.alerts[] | select(.labels.team=="sre")'
curl -s --cacert docker/certs/ca/rootCA.pem https://localhost:9093/api/v2/alerts | jq '.[] | select(.labels.team=="sre")'
```

## 6. 阈值调整与回滚

- 阈值与窗口是初始校准值；调整前先确认 28 天真实流量与错误分布，另起变更并同步本 Runbook。
- 回滚：移除 `alerts/slo-alerts.yml`、`rules/slo.yml` 中新增的 7 条规则与 Alertmanager 的 SRE 路由/抑制，热加载 Prometheus 与 Alertmanager；既有告警与 SLO 看板不受影响。

## 7. 相关文件

- 告警规则：`docker/scripts/prometheus/alerts/slo-alerts.yml`
- 录制规则：`docker/scripts/prometheus/rules/slo.yml`
- 规则测试：`docker/scripts/prometheus/tests/slo_alerts_test.yml`
- 回归脚本：`scripts/regress/slo.sh`
- 口径与看板：[11-可观测性设计](./11-可观测性设计.md#slo-基线)
