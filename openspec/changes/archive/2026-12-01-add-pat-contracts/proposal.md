# Proposal

## Why

CLI 的 `TokenCommand` 通过 `GatewayClient` 调用 auth 的 `/api/auth/tokens` 管理个人访问令牌：签发、列表、撤销。这些调用目前没有契约；auth 改变响应字段、状态码或信封结构时，CLI 只会在运行时失败。

现有 `AuthContractBase` 只装配 `AuthController`，`PersonalAccessTokenController` 不在提供者验证范围内。

## What Changes

- 在 `iboot-auth` 增加 PAT 契约：`POST /api/auth/tokens`、`GET /api/auth/tokens`、`DELETE /api/auth/tokens/{id}`，断言 CloudEvents + `Result` 信封与 CLI 实际读取的字段。
- 扩展 `AuthContractBase`：加入 `PersonalAccessTokenController`，Mock `PersonalAccessTokenService`，并在测试前设置交互式会话的安全上下文（`userId`，`pat=false`）。
- 在 `iboot-cli` 增加消费者契约测试：用 auth 桩构造真实 `GatewayClient`，覆盖签发、列表、撤销，并断言 `ApiResponse` 解析结果。
- CLI POM 增加 `spring-cloud-starter-contract-stub-runner` 测试依赖与 surefire `maven.repo.local`。
- CI 的 auth 提供者过滤加入 PAT 生成测试类，新增 CLI 消费者步骤；同步文档 29、ROADMAP 与 i18n 锁。
- 非目标：OIDC token 端点与门户 TS 消费者、JWKS 边（由 `add-jwks-contract` 单独处理）、gateway 其余路由、消息契约与远程 stub 仓库。

## Capabilities

### New Capabilities

无。本变更扩展现有能力。

### Modified Capabilities

- `consumer-driven-contracts`: 增加 PAT 管理接口的提供者契约与 CLI 消费者测试。

## Impact

- 提供者：`iboot-auth` 的契约资源与 `AuthContractBase`。
- 消费者：`iboot-cli` 的 `GatewayClient` 契约测试、测试依赖与 surefire 配置。
- CI：`.github/workflows/regress.yml` 增加 PAT 提供者过滤与 CLI 消费者步骤。
- 文档：`docs/zh/29-消费者驱动契约测试.md`、`docs/en/29-consumer-driven-contract-testing.md`、`ROADMAP.md`、`docs/en/i18n-lock.json`。
