# Tasks

## 1. 指标来源与 SLI 口径

- [x] 1.1 在运行中的 gateway 与 system 上确认 `http_server_requests_seconds_count` 的实际标签形态（`application`、`status`、`uri`、`method`），把可用过滤条件记录到 `docs/11` 的 SLO 章节。验证：对两个服务各执行一次 `https://localhost:19192/api/v1/query` 查询，返回非空序列且 `uri` 过滤后不再包含 actuator 抓取。
- [x] 1.2 为 `iboot-gateway` 增加 `management.metrics.distribution.percentiles-histogram.http.server.requests=true` 与 `percentiles=0.95,0.99`，并增加 `slo.http.server.requests=1s` 以保证有精确的 1s 桶。验证：重启网关后 `/actuator/prometheus` 中出现 `http_server_requests_seconds_bucket{...,le="1.0"}`，且 `le="1.0"` 的累计计数随时间增长。
- [x] 1.3 在运行环境中对比 system 的标准 WebMvc `http.server.requests` 与 `MonitorFilter` 手工 Timer 的序列；确认同名重复且标准指标因标签集合冲突注册失败后，删除 `MonitorFilter` 中的 Timer 记录并保留 `api.requests.total`。验证：重启后 system 日志不再出现 `registration has failed`，`/actuator/prometheus` 中的标准指标带 `error`/`exception` 标签；现有后端总览看板仍有数据。
- [x] 1.4 固化 SLI 口径：可用性 = 非 5xx / 总数，延迟 = `le="1"` / 总数，统一排除 `uri=~".*actuator.*"`；4xx 计为好请求。验证：`slo_test.yml` 的 `known-counts-999-good-995-fast` 用例用 1000 总数、1 个 5xx、995 个 ≤1s 得到可用性 0.999、延迟 0.995，`promtool test rules` 通过。

## 2. 录制规则与规则测试

- [x] 2.1 新增 `docker/scripts/prometheus/rules/slo.yml`，记录 `slo:availability:ratio1h|6h|1d` 与 `slo:latency:ratio1h|6h|1d` 共 6 条规则；两条 SLI 都带 `application` 标签并排除 actuator。验证：`docker run --rm --entrypoint promtool -v "$PWD/docker/scripts/prometheus:/etc/prometheus:ro" prom/prometheus:v3.16.0 check rules /etc/prometheus/rules/slo.yml` 通过。
- [x] 2.2 在 `prometheus.yml` 与 `prometheus.docker.yml` 的 `rule_files` 中加入 `rules/*.yml`。验证：调用 `/-/reload` 后 `https://localhost:9090/api/v1/rules` 出现 `slo` 规则组，且 6 条规则均为 `health=ok`。
- [x] 2.3 新增 `docker/scripts/prometheus/tests/slo_test.yml`，用合成序列覆盖：正常流量下可用性/延迟比例、5xx 抬高燃烧率、actuator 请求被排除、零流量时规则不产生伪造的 100%。验证：`docker run --rm --entrypoint promtool -v "$PWD/docker/scripts/prometheus:/etc/prometheus:ro" prom/prometheus:v3.16.0 test rules /etc/prometheus/tests/slo_test.yml` 全部通过。
- [x] 2.4 确认零流量行为：在没有任何业务请求时，录制序列为 NaN 或不产生样本，而不是 1。验证：`slo_test.yml` 的 `zero-traffic-does-not-fake-100` 用例通过；运行期无业务流量时查询 `slo:availability:ratio1h` 为空。

## 3. 28 天 SLO 与 Grafana 看板

- [x] 3.1 在 `docker/scripts/grafana/provisioning/dashboards/custom/iboot-slo-dashboard.json` 中实现 28 天 instant 查询：可用性、延迟达标率、p99、错误预算剩余比例与绝对请求数；数据源使用 `${datasource}`，只提供 Thanos。验证：查询结果与手算的 `(1 - 5xx/总数) / 0.001`、`(1 - 慢请求/总数) / 0.01` 一致；无 5xx 时用 `or 0 * total` 回退为 100% 而不是空值。
- [x] 3.2 完成看板四段结构（SLO 总览、错误预算、流量与可信度、口径说明），uid 为 `iboot-slo`，随 `iBoot Custom` provider 自动供给。验证：重启 Grafana 后 `/api/dashboards/uid/iboot-slo` 返回 200，看板包含 24 个面板；`service` 变量默认 All，gateway 与 system 的数据同时展示。
- [x] 3.3 加入 1h/6h/1d 燃烧率面板与 1x 参考线，数据来自录制规则；加入 `slo:availability:ratio1d` / `slo:latency:ratio1d` 的趋势面板。验证：燃烧率随 5xx 比例变化，参考线位置正确；数据源变量只提供 Thanos，28 天与短窗口面板都从 Thanos 取数，避免本地 24h 数据被误当 28 天窗口。
- [x] 3.4 加入「口径说明」Markdown 面板，列出指标名、actuator 排除条件、28 天窗口、99.9%/99% 目标、1s 延迟阈值、低流量阈值与 `docs/11` 链接。验证：面板内容与 `docs/11` 的 SLO 章节逐项一致，不存在未部署的数据源或指标引用。

## 4. 低流量与窗口未满

- [x] 4.1 在看板中加入窗口请求量面板，以 10,000 请求/28 天为低流量阈值；低于阈值时显示「低流量，SLO 结论仅供参考」。验证：当前环境请求量约 8.4/1.1，远小于阈值，看板值映射配置为低流量文案；恢复阈值逻辑后文案随数值变化。
- [x] 4.2 加入数据覆盖天数面板：`max(count_over_time(http_server_requests_seconds_count{...}[28d])) * 15 / 86400`；小于 28 时显示「窗口未满」。验证：当前环境覆盖约 0.001 天，看板值映射配置为「窗口未满」；数据满 28 天后映射切换为「已满」。
- [x] 4.3 在 `docs/11` 记录低流量阈值 10,000 的取值理由（99.9% 下约 10 个允许错误，单次 5xx 会摆动超过 0.1%）以及覆盖天数的估算方式与误差。验证：文档中的阈值、理由与看板查询一致。

## 5. 回归与持续集成

- [x] 5.1 新增 `scripts/regress/slo.sh`：查询 Thanos 确认两个服务的 `slo:availability:ratio1h`、`slo:latency:ratio1h` 序列存在；`GRAFANA_ADMIN_PASSWORD` 存在时查 Grafana API 确认 `iboot-slo` 看板；失败时输出缺失的规则或看板。验证：在完整 observability 栈上通过（8/8）；临时把 `SLO_THANOS_URL` 指向不可达地址后失败并指出缺失序列。
- [x] 5.2 把 `slo.sh` 接入 `scripts/regress/regress.sh` 的检查序列。验证：全量 `bash scripts/regress/regress.sh` 输出「12l. SLO 基线」段并通过（8/8）；其他检查按 lean 模式（关闭 ops/Kafka）运行，未因 SLO 改动新增失败。
- [x] 5.3 在全栈 CI 任务中执行 `promtool test rules` 与 `slo.sh`；PR 任务只做静态检查（规则文件与看板 JSON 存在）。验证：本地按工作流命令逐条执行成功（静态检查 + `promtool check/test`），PR 检查不依赖运行中的监控栈。
- [x] 5.4 记录并复现负向场景：某服务未上报 SLI 指标或规则未加载时，`slo.sh` 以非零退出并指出具体缺失项。验证：将 `SLO_THANOS_URL` 指向不可达地址后执行，得到 4 条明确的缺失序列信息且 exit=1；恢复后重新通过。

## 6. 文档与路线图

- [x] 6.1 在 `docs/11-可观测性设计.md` 增加「SLO 基线」章节：SLI 定义与 PromQL、28 天 SLO、错误预算公式、录制规则、Thanos 数据分层、低流量与窗口未满、回滚方式。验证：章节中的 28 天可用性/延迟/p99 查询已在本机 Thanos 执行，结果与看板一致。
- [x] 6.2 更新 `docs/README.md` 导航与 `ROADMAP.md`：§8.2 增加「SLI/SLO 基线」已完成行，§8.3 移除 R1，检查 §2 成熟度与 §10 R20 不矛盾。验证：ROADMAP 不再把 R1 列为未完成，链接可达。
- [x] 6.3 在文档中写明限制：28 天窗口依赖 Thanos 30 天原始保留；新环境未满 28 天时只展示实际窗口；1s 延迟阈值为初值，28 天后按真实数据另起变更评估。验证：三条限制在 `docs/11` 与 `design.md` 中一致；另记录 SSE 长连接会拉高 p99 的已知限制。

## 7. 集成验收

- [x] 7.1 宿主机开发端到端：启动 observability profile，执行登录与少量业务请求，等待录制规则产生数据；打开 `iBoot SLO 概览`，确认两个服务的达成率、预算、请求量、p99、覆盖天数与口径说明都有内容。验证：看板无空面板、无悬空数据源；`promtool test rules` 与 `slo.sh` 均通过；全量回归的 smoke 44/44 与 SLO 段 8/8。
- [x] 7.2 故障演练：停止 `iboot-system` 或构造网关 5xx，使可用性下降；确认错误预算剩余下降、燃烧率上升、看板标注与数值一致；恢复后确认预算停止下降。验证：停止 system 后 profile 请求返回 503、旧登录端点返回 500；可用性 0.9952→0.9725，燃烧率 4.77→27.46，5xx 速率 0.0035→0.0175；重启后 profile 返回 200，燃烧率回落至 27.11。
- [x] 7.3 回滚演练：移除 `rules/slo.yml`、`rule_files` 中的 `rules/*.yml` 与看板 JSON，热加载 Prometheus 并等待 Grafana 移除看板；确认监控栈无配置错误、既有告警与看板正常。验证：移除后 reload=200、SLO 录制组消失、看板 404、Prometheus `/-/ready`=200；恢复后 SLO 组 6 条规则 health=ok、看板 200，`ai-alerts`/`iboot-alerts`/`tls-alerts` 等既有告警组仍在。
- [x] 7.4 交付门禁：执行 `openspec validate add-slo-baseline --strict`、`promtool test rules`、`bash scripts/regress/slo.sh`，确认全部通过；检查 `git status` 不包含证书、令牌或运行期生成物。验证：三条命令均通过（slo.sh 8/8），`git diff --check` 通过，工作区只包含本变更应有的文件。

## Workflow follow-up

- 评审通过后归档变更，并在归档前确认 `openspec/specs/service-level-objectives/spec.md` 的 Purpose 与 §4/§6 文档一致。
