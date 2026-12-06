# Spec Delta

## ADDED Requirements

### Requirement: 审批与任务工具

智能体 SHALL 提供审批与任务的受控工具：审批待办、审批详情、批准请假、驳回请假、任务列表、任务执行日志与立即执行任务。每个工具 MUST 声明只读或可写、所需权限与参数 Schema，并 MUST 只调用提供方的内部工具端点。

#### Scenario: 查询审批待办

- **WHEN** 具备 `approval:approve` 权限的用户询问自己的待办
- **THEN** 智能体调用审批待办工具
- **AND** 只返回指派给该用户的待办

#### Scenario: 批准请假停在确认

- **WHEN** 模型选择批准请假工具
- **THEN** 运行停在待确认状态
- **AND** 不向审批服务发起通过请求

#### Scenario: 立即执行任务停在确认

- **WHEN** 模型选择立即执行任务工具
- **THEN** 运行停在待确认状态
- **AND** 不向调度服务发起执行请求

#### Scenario: 工具权限不足

- **WHEN** 用户缺少 `job:run` 等工具所需权限
- **THEN** 智能体在本地返回无权限结果
- **AND** 不发起下游调用

#### Scenario: 下游走内部工具端点

- **WHEN** 任一审批或任务工具执行
- **THEN** 下游请求发往 `/internal/agent-tools/**`
- **AND** 不使用公开的 `/api/**` 接口

### Requirement: 既有工具迁移到内部工具端点

查询用户、查询登录日志、查询备份概览与触发备份 MUST 改用提供方的内部工具端点，行为、权限与确认语义保持不变。工具 MUST NOT 因迁移改变返回字段的敏感值处理或结果裁剪规则。

#### Scenario: 既有只读工具走内部端点

- **WHEN** 用户调用查询用户或查询登录日志工具
- **THEN** 下游请求发往 `/internal/agent-tools/**`
- **AND** 返回结果与迁移前一致

#### Scenario: 既有写工具确认不变

- **WHEN** 模型选择触发备份工具
- **THEN** 仍停在待确认状态
- **AND** 确认后按原始参数执行一次

#### Scenario: 迁移不改权限

- **WHEN** 用户缺少 `backup:record:create`
- **THEN** 触发备份工具在本地被拒绝
- **AND** 不发起下游请求
