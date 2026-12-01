# Spec Delta

## ADDED Requirements

### Requirement: PAT 管理接口必须有消费者驱动契约

系统 SHALL 为 auth 的个人访问令牌接口维护契约，覆盖 CLI 实际调用的签发、列表与撤销。

- 契约 MUST 断言 CloudEvents + `Result` 信封，以及 CLI 读取的 `id`、`name`、`scopes`、`token`、`status` 字段。
- 提供者测试 MUST 在交互式会话的安全上下文中执行，不依赖 PAT 本身。
- 消费者测试 MUST 用 auth 桩构造真实 `GatewayClient`，并断言 `ApiResponse` 的解析结果。
- 使用 PAT 管理 PAT 被拒绝属于授权分支，由控制器测试覆盖，不纳入契约。

#### Scenario: CLI 签发个人访问令牌

- **WHEN** CLI 用 auth 桩向 `/api/auth/tokens` 发送签发请求
- **THEN** `ApiResponse` 成功，且 `data.token` 与契约一致

#### Scenario: CLI 列出个人访问令牌

- **WHEN** CLI 用 auth 桩查询 `/api/auth/tokens`
- **THEN** `ApiResponse` 成功，列表项包含契约中的 `name` 与 `status`

#### Scenario: CLI 撤销个人访问令牌

- **WHEN** CLI 用 auth 桩删除 `/api/auth/tokens/42`
- **THEN** `ApiResponse` 成功，且消息为撤销成功

#### Scenario: 提供者删除 CLI 依赖的字段

- **WHEN** 提供者从签发响应中移除 `token`，或从列表响应中移除 `status`
- **THEN** 提供者构建失败，指出对应契约与缺失字段
