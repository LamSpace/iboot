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
