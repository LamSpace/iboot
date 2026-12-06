# Spec Delta

## MODIFIED Requirements

### Requirement: 内部端点不进入外部路由

网关 MUST NOT 为 `/internal/**` 配置外部路由。网关回归测试 MUST 断言内部工具端点与内部触发端点不会命中任何外部路由，并 MUST 在出现意外路由时失败。

#### Scenario: 经网关访问内部工具端点返回 404

- **WHEN** 外部客户端经网关请求 `/internal/agent-tools/approval/todo`
- **THEN** 网关返回 404
- **AND** 请求不被转发到业务服务

#### Scenario: 经网关访问内部触发端点返回 404

- **WHEN** 外部客户端经网关请求 `/internal/agent-triggers/runs`
- **THEN** 网关返回 404
- **AND** 请求不被转发到 AI 服务

#### Scenario: 网关回归覆盖内部端点

- **WHEN** 网关回归测试运行
- **THEN** `/internal/agent-tools/**` 与 `/internal/agent-triggers/**` 不被判定为任何外部路由的覆盖路径
- **AND** 检查通过

#### Scenario: 既有外部路由不变

- **WHEN** 前端经网关请求 `/api/approval/todo`
- **THEN** 请求仍被转发到审批服务
- **AND** 内部端点规则不影响公开路由
