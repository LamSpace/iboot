# Spec Delta

## ADDED Requirements

### Requirement: 内部 Agent 触发端点的调用方

服务间授权 SHALL 为 `/internal/agent-triggers/**` 配置显式调用方列表，并 MUST 只允许 `iboot-workflow` 与 `iboot-job`。该规则 MUST 先于 `/api/**` 与通用 `/internal/**` 规则匹配，其他服务证书与匿名请求 MUST 被拒绝。

#### Scenario: 审批服务可以触发

- **WHEN** `iboot-workflow` 的客户端证书访问 `/internal/agent-triggers/runs`
- **THEN** 服务间授权通过
- **AND** 请求进入 JWT 与权限校验

#### Scenario: 任务服务可以触发

- **WHEN** `iboot-job` 的客户端证书访问 `/internal/agent-triggers/runs`
- **THEN** 服务间授权通过
- **AND** 请求进入 JWT 与权限校验

#### Scenario: 其他服务被拒绝

- **WHEN** `iboot-ai`、`iboot-gateway` 或 `iboot-monitor` 的客户端证书访问同一路径
- **THEN** 服务间授权返回 403
- **AND** 请求不进入业务处理

#### Scenario: 无证书被拒绝

- **WHEN** 请求没有可解析的客户端证书身份
- **THEN** 服务间授权按未授权处理
- **AND** 请求不进入业务处理
