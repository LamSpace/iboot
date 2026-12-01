# Design

## Context

参见 `proposal.md` 的 Why。当前 `JwkSetProvider` 在 kernel 中按 `jwt.jwk-set-uri` 拉取公钥集，`JwtSecurityConfig` 默认 `/oauth2/jwks`；auth 的 `AuthorizationServerConfig` 用 `JWKSource` 暴露 JWKS。现有 `AuthContractBase` 排除 `AuthorizationServerConfig`，只覆盖 `AuthController` 的登出等端点。

`AuthorizationServerConfig.loadOrGenerateRsaKey` 支持从 `iboot.auth.jwk-key-file` 读取 Nimbus `RSAKey` JSON；未配置时生成临时密钥。

## Goals / Non-Goals

**Goals:**

- 用真实 JWKS 端点验证契约，而不是手写一个控制器响应。
- 用固定 RSA 测试密钥让契约可以断言确定的 `kid`、`n`、`e`。
- 用真实 `JwkSetProvider` 从 auth 桩解析公钥。

**Non-Goals:**

- 不覆盖 OIDC token、授权码、用户信息等其它授权服务器端点。
- 不覆盖密钥轮换后的多密钥集合；契约只锁当前单一测试密钥。
- 不改变生产密钥加载逻辑或部署配置。

## Decisions

### 专用 `JwksContractBase` + SCC `baseClassMappings`

新增 `com.iboot.auth.contract.JwksContractBase`，用最小授权服务器测试配置暴露 `/oauth2/jwks`：

- `SecurityFilterChain` 应用 `OAuth2AuthorizationServerConfigurer`，只关心端点匹配；
- 提供 `JWKSource`、`AuthorizationServerSettings`、内存版 `RegisteredClientRepository`、`OAuth2AuthorizationService`、`OAuth2AuthorizationConsentService`；
- 不连接数据库或 Redis，不启用登录流程。

在 `iboot-auth` 的 SCC 配置中使用：

```xml
<baseClassMappings>
    <baseClassMapping>
        <contractPackageRegex>.*oidc.*</contractPackageRegex>
        <baseClassFQN>com.iboot.auth.contract.JwksContractBase</baseClassFQN>
    </baseClassMapping>
</baseClassMappings>
```

JWKS 契约放在 `contracts/oidc/jwks.yml`，命中映射；`contracts/auth/logout.yml` 继续使用默认 `AuthContractBase`。

备选方案是让 `AuthContractBase` 同时装配授权服务器。不采用：登出契约会被迫加载 OAuth2 服务与 Redis 替身，扩大所有 auth 契约的上下文和失败面。

### 固定 RSA 测试密钥，契约断言确定值

在 `iboot-auth/src/test/resources/jwks/` 放置一把仅用于测试的 Nimbus `RSAKey` JSON，`JwksContractBase` 用它构造 `JWKSource`。契约响应断言 `keys[0].kid`、`n`、`e` 等确定值；消费者桩使用同一把密钥的公钥部分。

备选方案是运行时生成密钥并用正则匹配 `n`/`e`。不采用：契约会退化成“存在一个字符串”，无法锁住字段名与结构；固定测试密钥的成本更低。

### 消费者测试直接使用 `JwkSetProvider`

在 `iboot-kernel` 增加 `JwkSetProviderContractTest`：

- 用 `StubRunnerExtension` 下载 `com.iboot:iboot-auth:1.0.0:stubs`；
- 用 `RestClient.builder().baseUrl(stubUrl)` 构造 `JwkSetProvider`；
- 调用 `resolve("test-kid")`，断言返回非空公钥且 `size()==1`。

kernel 增加 `spring-cloud-starter-contract-stub-runner` 测试依赖与 surefire `maven.repo.local`，与其他消费者模块一致。

### 契约只锁资源服务器需要的字段

请求为 `GET /oauth2/jwks`，无认证头。响应断言 `keys` 数组及 `kty`、`kid`、`use`、`alg`、`n`、`e`；不要求 `x5c`、`x5t` 等可选字段。`JwkSetProvider` 只按 `kid` 解析公钥，因此契约只需覆盖这些字段。

### CI 增加 JWKS 提供者与 kernel 消费者

- 提供者：`mvn -Pcontract -pl iboot-auth clean test -Dtest='AuthTest,JwksTest'`（生成类名以实际为准，必要时用 `Oidc*Test` 通配）。
- 消费者：`mvn -pl iboot-kernel test -Dtest=JwkSetProviderContractTest`。
- 桩安装步骤已包含 `iboot-auth`，不需要新增模块。

## Risks / Trade-offs

- [`baseClassMappings` 的包匹配行为与预期不一致] → 先用一个最小契约验证映射；若不可用，回退到单独的 `baseClassForTests` 模块或把 JWKS 契约放入独立测试模块。
- [最小授权服务器配置仍要求额外 Bean] → 提供内存版 OAuth2 服务；若启动失败，用 `@TestConfiguration` 仅注册 JWKS 端点所需的 `SecurityFilterChain` 与 `JWKSource`，不加载完整授权服务器。
- [固定测试私钥进入仓库] → 文件仅用于测试、命名明确、不用于任何部署；如安全扫描有要求，改为构建期生成并只提交公钥字段。
- [契约只覆盖单密钥，密钥轮换时可能漏测] → 明确为非目标；轮换逻辑由 `JwkSetProvider` 的既有单元测试覆盖。
- [JWKS 端点的 `Content-Type` 或缓存头随框架版本变化] → 契约只断言 JSON 结构与 `application/json`，不断言缓存头。
