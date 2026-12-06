# Spec Delta

## ADDED Requirements

### Requirement: 服务主体读取内部只读数据

服务主体 MAY 访问明确登记的内部只读端点，例如任务执行日志。提供方 MUST 同时校验服务间授权、令牌受众、签名、有效期、scope 与端点权限；MUST NOT 因主体是服务而跳过这些校验。服务主体 MUST NOT 获得用户身份、用户数据权限或写权限。

#### Scenario: 服务主体读取任务日志

- **WHEN** `iboot-ai` 以服务令牌访问 `/internal/agent-tools/job/{id}/logs`
- **THEN** 提供方校验服务授权、受众与 `job:log`
- **AND** 返回该任务的只读日志

#### Scenario: 服务主体访问用户接口

- **WHEN** 服务令牌访问 `/api/**`
- **THEN** 资源服务拒绝请求
- **AND** 不建立用户会话或用户数据权限

#### Scenario: 服务主体尝试写操作

- **WHEN** 服务令牌访问内部写端点或提交写工具
- **THEN** 提供方拒绝请求
- **AND** 不产生写副作用

#### Scenario: 用户数据权限不受影响

- **WHEN** 普通用户查询同一批数据
- **THEN** 仍按用户数据权限过滤
- **AND** 服务主体例外不扩大用户可见范围
