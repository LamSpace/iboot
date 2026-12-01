# Spec Delta

## ADDED Requirements

### Requirement: JWKS 端点必须有消费者驱动契约

系统 SHALL 为 auth 的 `/oauth2/jwks` 维护契约，覆盖资源服务器验签所依赖的 JWK 字段。

- 契约 MUST 断言 `keys` 数组以及 `kty`、`kid`、`use`、`alg`、`n`、`e`。
- 提供者测试 MUST 在固定测试签名密钥下验证真实端点，不依赖数据库、Redis 或完整 OAuth2 授权流程。
- 消费者测试 MUST 用 `JwkSetProvider` 从契约桩解析公钥，并断言 `kid` 命中。
- 契约 MUST NOT 断言可选字段（如 `x5c`）或密钥轮换后的额外密钥。

#### Scenario: 资源服务器解析 JWKS

- **WHEN** 资源服务器用 auth 的 JWKS 契约桩构造 `JwkSetProvider`
- **THEN** `resolve("test-kid")` 返回非空公钥，且缓存大小为 1

#### Scenario: 提供者删除必需 JWK 字段

- **WHEN** 提供者从 JWKS 响应中移除 `kid`、`n` 或 `e`
- **THEN** 提供者构建失败，指出对应契约与缺失字段

#### Scenario: 新增额外密钥不破坏契约

- **WHEN** 提供者在 `keys` 中新增一把未被消费者依赖的密钥
- **THEN** 既有契约仍然通过
