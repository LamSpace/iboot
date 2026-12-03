# Tasks

## 1. 录制规则与燃烧率告警

- [x] 1.1 在 `docker/scripts/prometheus/rules/slo.yml` 增加 7 条录制规则：`slo:availability:ratio5m|30m`、`slo:latency:ratio5m|30m`、`slo:requests:count1h|6h|1d`；全部按 `application` 聚合并排除 actuator。验证：`promtool check rules` 通过，且 `slo_test.yml` 原有 6 条比例规则用例仍全部通过。
- [x] 1.2 新增 `docker/scripts/prometheus/alerts/slo-alerts.yml`，实现可用性/延迟 × 快速/中速/慢速共 6 条告警；表达式使用 `and on (application)` 同时校验长短窗口与 1000 请求量门槛，标签含 `severity`、`team="sre"`、`slo`，注解含 `runbook_url`。验证：`promtool check rules docker/scripts/prometheus/alerts/slo-alerts.yml` 通过；`/api/v1/rules` 中出现 `slo-burn-rate` 规则组且 6 条规则 `health=ok`。
- [x] 1.3 确认快速/中速/慢速的 `for` 分别为 2m/15m/1h，critical 仅用于快速档，且 `$value` 展示的是长窗口燃烧率。验证：在规则文件中逐条核对；用一条临时高燃烧率序列查询告警表达式，返回值等于长窗口燃烧率而非 0/1。

## 2. Alertmanager 路由与抑制

- [x] 2.1 在 `docker/scripts/alertmanager/alertmanager.yml` 增加 `team="sre"` 路由（复用 webhook receiver，按 `alertname`/`application`/`slo` 分组，30s 分组等待、4h 重复）与 critical 抑制同应用同 SLI warning 的规则。验证：`docker run --rm -v "$PWD/docker/scripts/alertmanager:/etc/alertmanager:ro" prom/alertmanager:v0.35.0 amtool check-config /etc/alertmanager/alertmanager.yml` 通过。
- [x] 2.2 重载或重启 Alertmanager，确认 SRE 路由与抑制生效且既有 security 路由不变。验证：`/api/v2/status` 返回新配置；构造一条 `team="security"` 与一条 `team="sre"` 告警时分别命中对应 receiver。

## 3. 规则单元测试

- [x] 3.1 新增 `docker/scripts/prometheus/tests/slo_alerts_test.yml`，同时加载录制规则与告警规则，覆盖：双窗口高燃烧率触发快速档、仅 1h 高而 5m 正常不触发、长窗口请求数 900 不触发、无流量不触发、尖峰退出窗口后告警关闭。验证：`promtool test rules docker/scripts/prometheus/tests/slo_alerts_test.yml` 全部通过。
- [x] 3.2 为告警注解与标签补一个精确断言用例，确认 critical/warning、`team`、`slo`、`application` 与 `runbook_url` 均按设计输出。验证：`promtool test rules` 中该用例的 `exp_labels`/`exp_annotations` 与规则文件一致。

## 4. Runbook 与文档

- [x] 4.1 新增 `docs/zh/31-SLO 燃烧率告警与 Runbook.md`：告警总表、判据与公式、通用闭环、六条告警各自的定位/缓解/恢复、低流量护栏、本地模拟命令、回滚方式、1d/3d 取舍。验证：按文档命令在本地制造尖峰能触发告警，恢复后能确认 resolved；文中 `runbook_url` 锚点与告警规则一致。
- [x] 4.2 新增 `docs/en/31-slo-burn-rate-alerts-runbook.md`，与中文版结构、标题层级、代码块和链接一一对应。验证：`bash scripts/check-docs-i18n.sh --final` 对该 pair 无结构/链接差异。
- [x] 4.3 更新 `docs/zh/11-可观测性设计.md` 与 `docs/en/11-observability.md`，增加 §11.27 燃烧率告警摘要（档位、窗口、阈值、1000 护栏、Alertmanager 路由、Runbook 链接）并说明 1d 替代 3d 的原因。验证：两份文档的档位/阈值/窗口逐项一致，且与告警规则和 Runbook 一致。
- [x] 4.4 更新 `docs/zh/README.md` 与 `docs/en/README.md` 的文档索引，加入 31 的条目与一句话说明。验证：两处链接可达，中英文条目互相对应。
- [x] 4.5 在 `docs/en/i18n-lock.json` 的 `pairs` 中增加 31 的中英 pair，并用 `scripts/check-docs-i18n.sh --update-hashes` 刷新全部哈希。验证：`bash scripts/check-docs-i18n.sh --final` 通过，无 `inventory-missing` 或哈希不匹配。
- [x] 4.6 更新 `ROADMAP.md`：§8.2 增加 R2 已完成行，§8.3 移除 R2，更新 §2 成熟度；在 §8 或 §12 登记「本地 24h 保留下用 1d 替代 3d」及触发条件。验证：ROADMAP 不再把 R2 列为未完成；链接指向 31 与 docs/zh/11；窗口取舍与 design.md 一致。

## 5. 回归与持续集成

- [x] 5.1 扩展 `scripts/regress/slo.sh`：静态检查 `slo-alerts.yml` 含 6 条告警、两本 Runbook 存在；运行时查询 Prometheus `/api/v1/rules` 确认 `slo-burn-rate` 组存在且全部 `health=ok`。验证：完整 observability 栈上执行通过；临时移走告警文件后失败并指出缺失项。
- [x] 5.2 更新 `.github/workflows/regress.yml` 的 SLO 步骤：对 `rules/slo.yml`、`alerts/slo-alerts.yml` 执行 `check rules`，对两个测试文件执行 `test rules`，并执行 `amtool check-config`。验证：本地按工作流命令逐条执行成功；PR 阶段仍不依赖运行中的监控栈。
- [x] 5.3 记录负向场景：规则文件未加载或告警组缺失时 `slo.sh` 以非零退出；Alertmanager 配置语法错误时 `amtool check-config` 失败。验证：分别制造两种错误，得到明确报错且 exit=1；恢复后重新通过。

## 6. 集成验收

- [x] 6.1 本地端到端：用压测脚本对 gateway 产生 ≥1000 请求/小时，停掉 `iboot-system` 制造 5xx，确认可用性快速或中速告警触发、`team="sre"` 路由到 webhook、SLO 看板预算下降；重启 system 后确认告警 resolved。验证：告警在 Prometheus/Alertmanager 可见，恢复后状态为 inactive/resolved，Runbook 步骤可逐步执行。
- [x] 6.2 回滚演练：移除 `alerts/slo-alerts.yml`、`rules/slo.yml` 新增的 7 条规则、Alertmanager 的 SRE 路由与抑制，热加载 Prometheus/Alertmanager；确认既有 `iboot-alerts`、`ai-alerts`、`tls-alerts` 与 SLO 看板不受影响。验证：Prometheus `/-/ready`=200，既有规则组仍在，SLO 看板仍可查询。
- [x] 6.3 交付门禁：执行 `openspec validate add-slo-burn-rate-alerts --strict`、两个 `promtool check/test`、`bash scripts/regress/slo.sh`、`bash scripts/check-docs-i18n.sh --final`、`git diff --check`。验证：全部通过；`git status` 不含证书、令牌或运行期生成物。

## Workflow follow-up

- 评审通过后归档变更，确认 `openspec/specs/service-level-objectives/spec.md` 已吸收新增的燃烧率告警、护栏、路由与 Runbook 契约。
- 3d 长窗口保持触发条件：Prometheus 保留 ≥3d 或引入可评估 3d 的规则运行时，届时另起变更。
