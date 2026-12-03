# Spec Delta

## ADDED Requirements

### Requirement: Trace 与日志双向跳转

Grafana 中的 Trace 视图 MUST 提供跳转到同一请求日志的入口，日志记录中的追踪标识 MUST 提供跳转回对应 Trace 的入口。两端 MUST 复用现有的 Tempo 与 Elasticsearch 数据源和日志索引，MUST NOT 新增追踪或日志后端。

#### Scenario: 从 Trace 跳到同一请求的日志

- **WHEN** 操作者打开一条包含多个服务的 trace
- **THEN** 能一键打开按该 trace 的 `traceId` 过滤的日志视图
- **AND** 结果只包含该请求在相关服务产生的日志

#### Scenario: 从日志跳回 Trace

- **WHEN** 操作者查看一条带 `traceId` 的日志
- **THEN** 能一键打开该 `traceId` 对应的 Tempo trace
- **AND** 不需要手工复制标识再切换数据源

#### Scenario: 无追踪标识的日志不伪造链接

- **WHEN** 日志来自没有请求上下文的后台任务
- **THEN** 该日志不显示指向 Trace 的链接

#### Scenario: 新环境无需手工配置

- **WHEN** 以默认监控配置启动 Grafana
- **THEN** 两个方向的跳转都已随数据源声明式供给
- **AND** 不依赖在界面中临时添加数据源或链接

### Requirement: 从告警进入 Trace 查询

监控告警 MUST 提供进入 Trace 查询的入口。入口 MUST 使用告警的应用标识预过滤 trace，使操作者不需要手工选择服务或数据源；Prometheus 告警不携带具体 trace 标识，因此该入口 MUST 定位到 Trace 查询结果，而不是伪造一条具体 trace。

#### Scenario: 从告警打开按应用过滤的 Trace 查询

- **WHEN** 操作者从一条带应用标识的告警打开 Trace 入口
- **THEN** 查询界面默认选中 Tempo 数据源
- **AND** 结果按该告警的 `application` 过滤

#### Scenario: 从 Trace 继续到日志

- **WHEN** 操作者在告警打开的 Trace 结果中选择一条 trace
- **THEN** 能按 Trace 与日志双向跳转契约继续打开该请求的日志

#### Scenario: 追踪后端不可用时给出明确错误

- **WHEN** Grafana 或 Tempo 不可用
- **THEN** 入口显示明确的加载失败状态与重试路径
- **AND** 不显示空白页面
