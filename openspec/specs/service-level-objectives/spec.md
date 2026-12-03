# service-level-objectives Specification

## Purpose

为关键服务建立可复算、可追溯的可用性与延迟服务等级目标，使「当前是否在错误预算内」成为可观测事实，而不是阈值告警的推断。

## Requirements

### Requirement: SLI 口径与数据来源可追溯

系统 SHALL 为 `iboot-gateway` 与 `iboot-system` 定义可用性与延迟两类 SLI。可用性 SLI MUST 为「非 5xx 请求数 / 总请求数」；延迟 SLI MUST 为「耗时不超过 1s 的请求数 / 总请求数」。两者 MUST 排除 `/actuator/**` 自监控流量，且 MUST 能从现有 HTTP 请求计数与耗时直方图指标复算。

#### Scenario: 可用性 SLI 可复算

- **WHEN** 给定窗口内 5xx 与非 5xx 请求计数
- **THEN** 可用性等于非 5xx 请求数除以总请求数

#### Scenario: 延迟 SLI 可复算

- **WHEN** 给定窗口内耗时不超过 1s 的请求计数与总请求计数
- **THEN** 延迟达标率等于达标请求数除以总请求数

#### Scenario: 自监控流量被排除

- **WHEN** 窗口内包含 actuator 抓取请求
- **THEN** 可用性与延迟 SLI 都不把这些请求计入分子或分母

#### Scenario: 数据来源可追溯

- **WHEN** 查看任一 SLI 面板
- **THEN** 能看到所使用的指标名与过滤条件
- **AND** 该口径与文档登记一致

### Requirement: 28 天 SLO 与错误预算

两个服务 MUST 各有滚动 28 天的可用性 SLO 99.9% 与延迟 SLO 99%（等价于 p99 不超过 1s）。错误预算 MUST 按请求数计算，并展示剩余比例与消耗速度；达成率高于目标时预算为正，低于目标时为负。

#### Scenario: 达成率高于 SLO

- **WHEN** 28 天可用性为 99.95%
- **THEN** 错误预算剩余为正

#### Scenario: 错误尖峰消耗预算

- **WHEN** 窗口内 5xx 请求突然增加
- **THEN** 错误预算剩余下降且消耗速度上升

#### Scenario: 预算可复算

- **WHEN** 给定窗口总请求数与 SLO 目标
- **THEN** 允许的错误请求数等于总请求数乘以（1 减 SLO）

#### Scenario: 窗口未满

- **WHEN** 可用数据不足 28 天
- **THEN** 看板标注窗口未满
- **AND** 不展示伪造的满窗结论

### Requirement: 低流量可信度标注

看板 MUST 展示窗口内请求量，并在请求量低于登记阈值时标注「低流量，SLO 结论仅供参考」。阈值 MUST 有明确取值与理由；低流量期间的达成率与预算 MUST 仍可查看，但 MUST NOT 被表述为可信结论。

#### Scenario: 低流量标注

- **WHEN** 窗口请求量低于登记阈值
- **THEN** 看板显示低流量标注

#### Scenario: 流量充足

- **WHEN** 窗口请求量达到登记阈值
- **THEN** 看板不显示低流量标注

#### Scenario: 阈值可追溯

- **WHEN** 查看标注或文档
- **THEN** 能找到阈值取值与设定理由

### Requirement: 声明式 SLO 看板

监控栈 SHALL 预置一块 SLO 概览看板，覆盖两个服务的 SLO 达成率、错误预算、请求量与 p99。看板 MUST 以声明式方式供给，MUST 只引用已部署的数据源与已上报的指标，并 MUST 提供从总览下钻到单服务的入口。

#### Scenario: 新环境看板可用

- **WHEN** 以默认监控配置启动
- **THEN** SLO 看板出现在预置目录且数据源可用

#### Scenario: 两个服务都覆盖

- **WHEN** 打开 SLO 看板
- **THEN** gateway 与 system 均有各自的 SLO 面板

#### Scenario: 无悬空引用

- **WHEN** 检查看板中的查询
- **THEN** 每个数据源与指标都能在当前监控栈中解析

#### Scenario: 可下钻

- **WHEN** 从总览选择某个服务
- **THEN** 能进入该服务的明细视图

### Requirement: 短窗口录制规则与长窗口数据分层

短窗口（1h/6h/1d）SLI MUST 由录制规则预计算，燃烧率 MUST 能从这些序列直接导出而不重新扫描原始窗口；28 天窗口 MUST 查询现有长期存储中的原始序列。系统 MUST NOT 为满足 28 天窗口扩大 Prometheus 本地保留，且录制规则命名 MUST 稳定，供后续燃烧率告警复用。

#### Scenario: 规则可加载

- **WHEN** Prometheus 加载配置
- **THEN** 录制规则无语法错误并产生对应序列

#### Scenario: 长窗口走长存

- **WHEN** 查询 28 天 SLI
- **THEN** 数据来自现有长期存储，而不是本地短期保留

#### Scenario: 本地保留不变

- **WHEN** 检查 Prometheus 启动参数
- **THEN** 保留时长没有因为 SLO 被扩大

#### Scenario: 命名可复用

- **WHEN** 后续燃烧率告警引用短窗口信号
- **THEN** 能直接使用已录制的稳定序列

### Requirement: 复用现有监控栈

SLO 能力 MUST 复用现有指标采集、长期存储与看板供给链路，MUST NOT 为此新增常驻容器或第二套时序数据源。任何新增资源消耗 MUST 能在现有成本观测中看到。

#### Scenario: 无新增容器

- **WHEN** 启动 observability profile
- **THEN** 容器清单不因 SLO 能力增加

#### Scenario: 无第二数据源

- **WHEN** 查看 SLO 看板
- **THEN** 查询使用现有数据源

#### Scenario: 成本可见

- **WHEN** 评估规则与查询带来的资源变化
- **THEN** 能在现有监控中看到相应占用

### Requirement: SLO 回归检查

回归 SHALL 验证录制规则可加载、SLI 序列实际存在、SLO 看板已供给；任一失败 MUST 使全栈回归与 CI 失败，且 MUST 能在本地以同一命令复现。

#### Scenario: 全部就绪

- **WHEN** 监控栈与规则正常
- **THEN** 回归通过

#### Scenario: 缺少序列

- **WHEN** 某服务未上报 SLI 所需指标
- **THEN** 回归失败并指出缺失项

#### Scenario: 本地可复现

- **WHEN** 开发者执行与 CI 相同的命令
- **THEN** 得到与 CI 一致的检查结果

### Requirement: 多窗口燃烧率判据

可用性与延迟 SHALL 各定义三档燃烧率告警：快速 14.4x（长窗口 1h、短窗口 5m）、中速 6x（6h/30m）、慢速 1x（1d/6h）。告警 MUST 在长、短两个窗口同时超过阈值时触发；只有单窗口超阈值 MUST NOT 触发。

#### Scenario: 快速燃烧双窗口确认

- **WHEN** 1h 与 5m 窗口的可用性燃烧率同时超过 14.4x
- **THEN** 触发可用性快速燃烧告警

#### Scenario: 单窗口尖峰不触发

- **WHEN** 1h 窗口燃烧率超过 14.4x，但 5m 窗口未超过
- **THEN** 不触发快速燃烧告警

#### Scenario: 延迟中速燃烧

- **WHEN** 6h 与 30m 窗口的延迟燃烧率同时超过 6x
- **THEN** 触发延迟中速燃烧告警
- **AND** 告警标记的 SLI 为延迟

### Requirement: 燃烧率窗口受本地保留约束

燃烧率最长窗口 MUST 不超过时序库可真实计算的保留范围。本地 Prometheus 保留 24h 时，最长窗口 MUST 使用 1d；系统 MUST NOT 通过扩大 Prometheus 本地保留来伪算更长窗口。

#### Scenario: 24h 保留下使用 1d 长窗口

- **WHEN** 本地 Prometheus 保留为 24h
- **THEN** 慢速燃烧使用 1d + 6h 窗口
- **AND** 28 天 SLO 仍由 Thanos 长期存储提供

#### Scenario: 3d 窗口的启用条件

- **WHEN** Prometheus 保留达到 3d 或引入可评估 3d 窗口的规则运行时
- **THEN** 才允许另起变更增加 3d 长窗口

### Requirement: 低流量护栏

燃烧率告警 MUST 要求长窗口内请求数达到登记阈值 1000；低于阈值 MUST NOT 触发告警，且 MUST NOT 把该窗口的燃烧率表述为 SLO 违约。阈值 MUST 在告警注解与文档中可追溯。

#### Scenario: 流量不足时抑制告警

- **WHEN** 长窗口内请求数为 900 且燃烧率超过阈值
- **THEN** 不触发燃烧率告警

#### Scenario: 达到阈值时正常判定

- **WHEN** 长窗口内请求数达到 1000 且长短窗口都超过阈值
- **THEN** 按对应档位触发告警

#### Scenario: 阈值可追溯

- **WHEN** 查看告警注解或 Runbook
- **THEN** 能看到 1000 的取值与低流量抑制理由

### Requirement: 告警分级、路由与抑制

燃烧率告警 MUST 带 `severity`、`team`、`slo` 与 `application` 标签；快速燃烧 MUST 为 critical，中速与慢速 MUST 为 warning。Alertmanager MUST 将 `team="sre"` 路由到现有通知接收端，并在同应用同 SLI 的 critical 告警存在时抑制 warning；告警恢复后 MUST 发送 resolved 通知。

#### Scenario: 快速燃烧路由为 critical

- **WHEN** 可用性快速燃烧告警触发
- **THEN** 告警带 `severity="critical"`、`team="sre"`
- **AND** 被路由到 SRE 接收端

#### Scenario: critical 抑制同 SLI warning

- **WHEN** 同一应用与 SLI 同时存在 critical 与 warning 燃烧告警
- **THEN** warning 被抑制

#### Scenario: 恢复发送 resolved

- **WHEN** 燃烧率回落到阈值以下且告警关闭
- **THEN** Alertmanager 发送 resolved 通知

### Requirement: 每条告警有可执行 Runbook

每条燃烧率告警 MUST 带 `runbook_url` 注解，指向覆盖判据、确认、定位、缓解、恢复验证与本地模拟的 Runbook。Runbook MUST 能在本地按步骤执行并验证告警关闭。

#### Scenario: 注解指向对应章节

- **WHEN** 查看任一燃烧率告警
- **THEN** `runbook_url` 指向该告警的 Runbook 章节

#### Scenario: 本地按 Runbook 闭环

- **WHEN** 操作者按 Runbook 模拟错误尖峰
- **THEN** 能确认告警触发、执行缓解动作，并在恢复后确认告警关闭

#### Scenario: 新增告警必须补 Runbook

- **WHEN** 新增一条燃烧率告警规则
- **THEN** 同一变更中必须提供对应的 Runbook 章节

### Requirement: 燃烧率规则测试与回归

燃烧率规则 MUST 由合成数据测试覆盖快速触发、单窗口不触发、低流量抑制、无流量不产生告警与恢复关闭；回归 MUST 验证规则组已加载、告警规则健康且 Runbook 文件存在。任一检查失败 MUST 使 CI 失败。

#### Scenario: 合成数据测试通过

- **WHEN** 运行燃烧率规则测试
- **THEN** 双窗口触发、单窗口抑制、低流量抑制与恢复用例全部通过

#### Scenario: 规则未加载时回归失败

- **WHEN** 规则文件缺失或规则组未加载
- **THEN** 回归失败并指出缺失的规则组或规则

#### Scenario: 无流量不误报

- **WHEN** 两个服务都没有业务请求
- **THEN** 不产生燃烧率告警

### Requirement: 燃烧率告警带 Trace 查询入口

六条 SLO 燃烧率告警 MUST 带 `trace_url` 注解，指向按告警 `application` 预过滤的 Trace 查询入口。该注解 MUST 能从 Prometheus 告警规则中直接读取，MUST 使用现有 Grafana/Tempo 供给，且 MUST NOT 指向具体 trace 标识（Prometheus 告警不携带该标识）。

#### Scenario: 每条燃烧率告警都有入口

- **WHEN** 检查六条燃烧率告警规则
- **THEN** 每条都包含非空的 `trace_url` 注解

#### Scenario: 入口按应用过滤

- **WHEN** 打开某条告警的 `trace_url`
- **THEN** Trace 查询默认选中 Tempo 数据源
- **AND** 查询按该告警的 `application` 标签过滤

#### Scenario: 链接可追溯

- **WHEN** 查看告警注解或 Runbook
- **THEN** 能看到 `trace_url` 的用途与使用方式
