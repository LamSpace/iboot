# Proposal

## Why

SLO 基线已经把「当前是否在错误预算内」变成可观测事实，但告警仍是 `HighErrorRate`、`HighResponseTime` 这类固定阈值判断：它们不知道 99.9% / 99% 的目标，也不知道预算还剩多少。SRE Native 的分水岭是「告警和运维动作由 SLO 与错误预算驱动」，R2 正是把 R1 的录制序列接到告警与 Runbook 上，补上这条线最后一块可验收的缺口。

## What Changes

- **多窗口燃烧率告警**：对 `iboot-gateway` 与 `iboot-system` 的可用性（预算 0.1%）与延迟（预算 1%）各增加三档告警——快速燃烧 14.4x（1h + 5m）、中速燃烧 6x（6h + 30m）、慢速燃烧 1x（1d + 6h）。长短窗口同时超阈值才触发，避免单点抖动。
- **短窗口补充与流量护栏**：新增 5m/30m SLI 录制规则，以及 1h/6h/1d 请求量录制规则；告警要求长窗口请求量达到 1000，低于该量不触发，作为 R20 低流量噪声的落地措施。
- **Alertmanager 路由与抑制**：`team="sre"` 的告警走现有 webhook receiver，按告警名、应用与 SLO 分组；快速燃烧 critical 存在时抑制同应用同 SLO 的慢速 warning。
- **Runbook**：每条告警带 `runbook_url` 注解，新增中英双语 Runbook，覆盖判据、确认步骤、定位路径、缓解动作、恢复验证与本地模拟方法。
- **测试与回归**：`promtool test rules` 增加燃烧率与低流量护栏用例；SLO 回归检查规则组已加载、告警规则健康、Runbook 文件存在；CI 同步执行。
- **文档与路线图**：更新 `docs/zh/11`、`docs/en/11`、两份 README 索引与 i18n 锁定文件；ROADMAP 将 R2 标记完成并登记窗口取舍。
- **窗口取舍（相对 ROADMAP 的一处明确偏差）**：本地 Prometheus 只保留 24h，无法真实计算 3d 窗口；本变更用 1d 作为本地可计算的最长窗口，不扩大保留、不新增 Thanos Ruler。等保留时长 ≥3d 或引入 Thanos Ruler 时再补 3d，登记为触发条件。
- **非目标**：R3 Trace-Log 关联；R4 上云 ARMS/SLS；Grafana 统一告警；新增业务埋点；修改 SLO 目标或 1s 延迟阈值；任何新的常驻容器或第二套时序数据源。

## Capabilities

### New Capabilities

- 无。

### Modified Capabilities

- `service-level-objectives`: 在既有 SLI/SLO、错误预算与录制规则之上，增加多窗口燃烧率告警、低流量护栏、Alertmanager 路由/抑制、Runbook 与对应回归契约。

## Impact

- **Prometheus 规则**：`docker/scripts/prometheus/rules/slo.yml` 增加 5m/30m SLI 与 1h/6h/1d 请求量录制规则；新增 `docker/scripts/prometheus/alerts/slo-alerts.yml` 六条告警规则。
- **Alertmanager**：`docker/scripts/alertmanager/alertmanager.yml` 增加 `team="sre"` 路由与 critical→warning 抑制。
- **测试与回归**：`docker/scripts/prometheus/tests/` 增加燃烧率/护栏用例；`scripts/regress/slo.sh` 增加告警与 Runbook 检查；`.github/workflows/regress.yml` 执行新增规则测试。
- **文档**：新增 `docs/zh/31-SLO 燃烧率告警与 Runbook.md` 与 `docs/en/31-slo-burn-rate-alerts-runbook.md`；更新 `docs/zh/11`、`docs/en/11` 与两份 README 索引；同步 `docs/en/i18n-lock.json`；更新 `ROADMAP.md`。
- **无应用代码改动**：不修改 Java 服务、网关路由或数据库；不改变现有告警文件与 SLO 看板口径。
- **成本**：新增规则只读取已采集指标，不新增容器、不扩大保留、不增加长期存储；告警评估频率沿用 Prometheus 15s。
