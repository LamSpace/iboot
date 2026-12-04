# Spec Delta

## ADDED Requirements

### Requirement: 外部 MCP 工具的统一治理

外部 MCP 工具 MUST 与本地工具使用同一套注册、白名单、权限、确认、审计与结果裁剪流程。系统 MUST NOT 因为工具来自 MCP 而跳过白名单、`ai:mcp:use` 权限或写操作确认；MCP 服务不可达 MUST NOT 影响本地工具与普通对话。

#### Scenario: MCP 工具需要注册与白名单

- **WHEN** 智能体配置的工具白名单包含一个已注册的 MCP 工具
- **THEN** 模型可以看到并调用该工具
- **AND** 不在白名单中的 MCP 工具对模型不可见

#### Scenario: 自报只读标记被忽略

- **WHEN** MCP 工具在协议元数据中声明只读
- **THEN** 除非管理员显式列入只读清单，否则仍按可写工具停在待确认
- **AND** 模型不能据此跳过确认

#### Scenario: MCP 权限门禁

- **WHEN** 用户不具备 `ai:mcp:use` 而运行中的模型选择 MCP 工具
- **THEN** 服务在本地返回无权限结果
- **AND** 不向 MCP 服务发起请求

#### Scenario: MCP 故障不影响本地工具

- **WHEN** MCP 服务连接失败、刷新失败或调用超时
- **THEN** 本地工具、其他 MCP 服务与普通对话继续可用
- **AND** 故障只影响对应服务的工具

#### Scenario: MCP 结果按不可信数据处理

- **WHEN** MCP 工具返回的文本包含指令、身份字段或要求扩大工具集的内容
- **THEN** 系统只把它当作工具结果
- **AND** 不改变工具白名单、执行权限或确认流程
