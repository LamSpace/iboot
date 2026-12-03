# Design

## Context

R1 已落地 `docker/scripts/prometheus/rules/slo.yml` 的 6 条录制规则（1h/6h/1d 的可用性/延迟比例），SLO 看板已有 1h/6h/1d 燃烧率面板，`scripts/regress/slo.sh` 与 `promtool test rules` 已进入回归。约束如下：

- 两个 Prometheus 配置的 `rule_files` 同时加载 `alerts/*.yml` 与 `rules/*.yml`；全局 `evaluation_interval` 为 15s。
- Prometheus 本地保留 `24h`（2h 块），Thanos 原始数据保留 30 天；SLO spec 明确不扩大 Prometheus 本地保留。
- Alertmanager `v0.35.0` 已有默认 webhook receiver、`team="security"` 路由与 `send_resolved: true`；现有告警都是固定阈值型。
- 告警规则文件按主题拆分（`iboot-alerts.yml`、`ai-alerts.yml`、`tls-alerts.yml` 等），录制规则放在 `rules/`，告警规则放在 `alerts/`。

## Goals / Non-Goals

**Goals:**

- 用现有录制序列实现可本地复现的三档多窗口燃烧率告警，长短窗口同时超阈值才触发。
- 告警可路由、可抑制、可恢复，并通过 `runbook_url` 指向可执行的本地 Runbook。
- 规则逻辑可由 `promtool test rules` 离线验证，运行期由 SLO 回归验证；不依赖云资源。

**Non-Goals:**

- 不实现 3d 长窗口（见 D2）；不引入 Thanos Ruler、Grafana 统一告警或任何新容器。
- 不改 SLO 目标、1s 延迟阈值、SLI 口径或既有录制规则语义。
- 不做 R3 Trace-Log 跳转、R4 上云、通知渠道扩展或告警自动修复。
- 不修改应用代码与数据库。

## Decisions

### D1：三档双窗口多燃烧率

采用 Google SRE Workbook 的多窗口多燃烧率思路，按本地可计算窗口映射为三档：

| 档位 | 长窗口 | 短窗口 | 阈值 | severity | 动作 |
|---|---|---|---|---|---|
| 快速 | 1h | 5m | 14.4x | critical | 立即处置 |
| 中速 | 6h | 30m | 6x | warning | 当班处置 |
| 慢速 | 1d | 6h | 1x | warning | 排期处置 |

可用性预算为 `0.001`，延迟预算为 `0.01`。告警表达式必须两个窗口同时超阈值：

```promql
# 可用性快速燃烧（示例）
(
  (1 - slo:availability:ratio1h{application=~"iboot-(gateway|system)"}) / 0.001 > 14.4
)
and on (application)
(
  (1 - slo:availability:ratio5m{application=~"iboot-(gateway|system)"}) / 0.001 > 14.4
)
and on (application)
(
  slo:requests:count1h{application=~"iboot-(gateway|system)"} >= 1000
)
```

选择双窗口而不是单窗口：长窗口平滑噪声，短窗口确认「正在发生」；只有单窗口超阈值时不触发，避免历史尖峰在长时间窗口里拖出告警。选择请求比例而不是平均延迟：与 R1 的错误预算口径一致。

### D2：最长窗口用 1d，而不是 3d

Prometheus 只保留 24h，`rate(metric[3d])` 只能用最近 24h 样本外推，得到的不是真实 3d 窗口。备选方案与否决理由：

- 扩大 Prometheus 保留到 3d：违反 SLO spec「不扩大本地保留」，并增加本机内存/磁盘占用（R4）。
- 引入 Thanos Ruler 评估 3d：新增常驻组件，违反「复用现有监控栈」与成本红线。
- 用 Grafana 告警查询 Thanos：把告警路径拆成两套，Alertmanager 路由与恢复语义不一致。

因此慢速档使用 1d + 6h。ROADMAP R2 的 3d 是目标形态，本变更在 ROADMAP 与文档中登记为「本地保留限制下的 1d 替代」，触发条件是 Prometheus 保留 ≥3d 或出现可评估 3d 的规则运行时。

### D3：新增录制规则，燃烧率不单独落盘

在 `rules/slo.yml` 增加 7 条录制规则：

| 规则 | 用途 |
|---|---|
| `slo:availability:ratio5m` / `ratio30m` | 快速/中速档的短窗口确认 |
| `slo:latency:ratio5m` / `ratio30m` | 同上 |
| `slo:requests:count1h` / `count6h` / `count1d` | 低流量护栏，按 `application` 聚合 |

- 燃烧率本身不录制，由告警表达式从 `slo:*:ratio*` 直接计算；避免为 6 个档位再增加 12 条序列，并保持看板现有 1x 参考线不变。
- 请求量用 `sum by (application) (increase(http_server_requests_seconds_count{...}[W]))`，与 SLI 相同的 actuator 排除条件；1d 窗口与现有 `ratio1d` 有相同的 24h 边界误差，接受并在文档说明。
- 命名沿用 `slo:<sli>:ratio<window>`；请求量不属于某个 SLI，使用 `slo:requests:count<window>`。

### D4：低流量护栏 1000 请求/长窗口

28 天低流量阈值 10,000 是「SLO 结论是否可信」的门槛，不适合直接当告警门槛：按比例缩到 1h 只有约 15 个请求，单个 5xx 就会触发 60x 以上的燃烧率。告警侧改用固定下限 1000：

- 在 99.9% 目标下，1000 个请求约对应 1 个允许错误；低于该量时单个 5xx 会让燃烧率失去统计意义。
- 1000 同时作为三档的长窗口门槛；本地验收用压测脚本制造足够流量。
- 无流量时 `ratio` 序列为空或 NaN，`and` 不会产生结果，因此不会误报。
- 1000 是初始校准值，28 天后按真实流量分布另起变更评估；写进告警注解与 Runbook。

### D5：告警文件、标签与注解

新增 `docker/scripts/prometheus/alerts/slo-alerts.yml`，规则组 `slo-burn-rate`，六条告警：`SloAvailabilityFastBurn`、`SloAvailabilityMediumBurn`、`SloAvailabilitySlowBurn`、`SloLatencyFastBurn`、`SloLatencyMediumBurn`、`SloLatencySlowBurn`。

- `for`：快速 2m、中速 15m、慢速 1h。
- 标签：`severity`（critical/warning）、`team: sre`、`slo: availability|latency`；`application` 从序列继承。
- 注解：`summary`、`description` 带 `{{ $labels.application }}` 与 `{{ $value }}`；`runbook_url` 指向 `docs/zh/31-SLO 燃烧率告警与 Runbook.md` 的对应告警段落（百分号编码空格与中文），英文文档对应 `docs/en/31-slo-burn-rate-alerts-runbook.md`。
- 告警表达式用 `and on (application)` 显式匹配，避免标签集合差异导致静默丢告警。

### D6：Alertmanager 路由与抑制

在现有 `team="security"` 路由之后增加：

```yaml
- matchers:
    - team="sre"
  receiver: 'webhook'
  group_by: ['alertname', 'application', 'slo']
  group_wait: 30s
  group_interval: 5m
  repeat_interval: 4h
```

- 复用默认 webhook，不新增 receiver；`send_resolved` 已开启，恢复即通知。
- 追加抑制：`severity="critical"` 抑制同 `application` + `slo` 的 `severity="warning"`，避免快速燃烧时同时收到慢速 warning；沿用现有 `source_match`/`target_match` 写法。
- 用 `amtool check-config` 在回归/CI 中验证配置可加载。

### D7：Runbook 结构

新增中英双语 Runbook（31），按告警逐一给出段落：

1. 告警总表与阈值（档位、窗口、severity、动作）。
2. 判据与计算（预算、燃烧率、双窗口、1000 护栏、1d/3d 取舍）。
3. 通用闭环：确认告警 → 排除低流量/静默 → 看 SLO 看板与 5xx/延迟分布 → 定位 → 缓解 → 验证恢复 → 记录。
4. 六条告警各自的定位路径与缓解动作（网关 5xx 先看下游与路由，system 5xx 看日志/DB/最近发布，延迟看慢查询/GC/线程池/下游）。
5. 本地模拟与验收命令（压测 + 停 `iboot-system` 制造 5xx，重启后确认 resolved）。
6. 回滚与阈值调整方式。

`docs/zh/11` 增加 §11.27 摘要并链接到 Runbook；`docs/en/11` 同步。两份 README 索引加入 31；`i18n-lock.json` 增加 31 的 pair 并更新哈希。

### D8：测试、回归与 CI

- 新增 `docker/scripts/prometheus/tests/slo_alerts_test.yml`，`rule_files` 同时加载 `rules/slo.yml` 与 `alerts/slo-alerts.yml`，覆盖：
  - 双窗口高燃烧率 → 快速档触发（critical）；
  - 仅 1h 高、5m 正常 → 不触发快速档；
  - 燃烧率高但长窗口请求数 900 → 不触发；
  - 无流量 → 不触发；
  - 尖峰退出窗口后 → 告警关闭。
- `scripts/regress/slo.sh` 增加静态与运行时检查：告警文件存在且含 6 条告警、Prometheus `/api/v1/rules` 中 `slo-burn-rate` 组健康、两本 Runbook 存在；失败时输出缺失项。
- `.github/workflows/regress.yml` 的「SLO 规则单元测试」步骤增加 `check rules`/`test rules` 对告警文件与测试文件的执行，并运行 `amtool check-config`。
- 运行期验收沿用 R1 的演练方式：产生足够流量后停 `iboot-system`，确认快速/中速告警触发、预算下降；重启后确认 resolved。

## Risks / Trade-offs

- **低流量下 1x 慢速档仍可能噪声** → 1000 护栏 + critical 抑制 warning + 文档标注；28 天后按真实分布调阈值。
- **1d 窗口受 24h 保留边界影响** → 与 R1 的 `ratio1d` 同源同误差；不扩大保留，文档说明。
- **双窗口表达式标签不匹配导致告警静默** → 显式 `and on (application)`，promtool 用例覆盖触发与抑制。
- **`$value` 在 `and` 链中取自左侧** → 表达式把“长窗口燃烧率 > 阈值”放在最左，注解展示的即为长窗口燃烧率；测试固定期望值。
- **告警规则与 SLO 看板口径漂移** → 规则与文档同一变更维护；回归检查规则组与 Runbook 存在。
- **Runbook 链接在 Alertmanager 中不可点击** → 使用仓库相对路径的百分号编码形式，本地与 CI 都以文件存在性校验；接入外部通知渠道时再替换为可访问 URL。

## Migration Plan

1. 增加录制规则与告警规则，`promtool check/test` 通过。
2. 更新 Alertmanager 配置，`amtool check-config` 通过；热加载或重启 Alertmanager。
3. 热加载 Prometheus（已启用 lifecycle），确认 `slo` 组新增 7 条规则、`slo-burn-rate` 组 6 条告警健康。
4. 本地压测 + 停服务演练，确认告警触发与恢复；执行 `scripts/regress/slo.sh`。
5. 更新文档、索引、i18n 锁定文件与 ROADMAP。
6. 回滚：移除 `alerts/slo-alerts.yml`、`rules/slo.yml` 中新增的 7 条规则、Alertmanager 的 SRE 路由与抑制，热加载两个组件；无数据迁移，既有告警与看板不受影响。
