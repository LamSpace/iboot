# Proposal

## Why

所有资源服务器都通过 kernel 的 `JwkSetProvider` 拉取 auth 的 `/oauth2/jwks`，用公钥验证自包含 JWT。这条边目前没有契约：auth 改变 JWK 字段、`kid` 或密钥序列化方式时，提供者构建不会失败，所有依赖服务会在运行时验签失败。

现有 `AuthContractBase` 明确排除了 `AuthorizationServerConfig`，因此 JWKS 端点完全没有提供者验证。

## What Changes

- 在 `iboot-auth` 增加 `GET /oauth2/jwks` 契约，断言 `keys` 数组以及 `kty`、`kid`、`use`、`alg`、`n`、`e`。
- 新增专用 `JwksContractBase` 与最小授权服务器测试配置：使用固定 RSA 测试密钥，启动真实 JWKS 端点，不依赖数据库、Redis 或完整 OAuth2 授权流程。
- 使用 SCC `baseClassMappings` 将 JWKS 契约映射到 `JwksContractBase`，保持 `AuthContractBase` 只负责登出等控制器契约。
- 在 `iboot-kernel` 增加消费者契约测试：用 auth 桩调用真实 `JwkSetProvider`，断言固定 `kid` 能解析出公钥。
- CI 增加 JWKS 提供者与 kernel 消费者测试；同步文档 29、ROADMAP 与 i18n 锁。
- 非目标：OIDC token 端点与门户 TS 消费者、gateway 其余路由、RocketMQ 消息契约、远程 stub 仓库、密钥轮换后的多密钥契约。

## Capabilities

### New Capabilities

无。本变更扩展现有能力。

### Modified Capabilities

- `consumer-driven-contracts`: 增加 auth JWKS 端点的提供者契约与 kernel 消费者测试，覆盖资源服务器验签依赖的最小 JWK 字段集。

## Impact

- 提供者：`iboot-auth` 的契约资源、`JwksContractBase`、SCC `baseClassMappings` 与固定 RSA 测试密钥。
- 消费者：`iboot-kernel` 的 `JwkSetProvider` 契约测试与测试依赖。
- CI：`.github/workflows/regress.yml` 增加 JWKS 提供者与 kernel 消费者步骤。
- 文档：`docs/zh/29-消费者驱动契约测试.md`、`docs/en/29-consumer-driven-contract-testing.md`、`ROADMAP.md`、`docs/en/i18n-lock.json`。
