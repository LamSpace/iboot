# Design

## Context

当前服务间「代表用户调用」的做法是转发用户的原始 JWT：`iboot-ai` 的 `AdminApiClient`、`JobApiClient`、`PermissionScopeClient`、`AdminOrgSnapshotClient`，以及 `iboot-file`、`iboot-job`、`iboot-monitor` 的 `PermissionScopeClient` 都从当前请求取出 Bearer 令牌，原样带给下游。令牌没有受众概念，也无法在服务边界上收窄权限。

认证服务使用 Spring Authorization Server 7.0.3，已经提供 RFC 8693 的请求转换器、grant 类型常量与客户端认证；但内置 `OAuth2TokenExchangeAuthenticationProvider` 通过 `OAuth2AuthorizationService.findByToken(subjectToken)` 查找主体令牌的授权记录，而本项目：

- 授权记录由 `InMemoryOAuth2AuthorizationService` 保存（`SessionAwareAuthorizationService` 只包了撤销），多实例下不共享；
- PAT 由 `PersonalAccessTokenService` 直接用 `JwtEncoder` 签发，不写入授权记录；
- 资源端 `JwtAuthenticationFilter.authenticateStateless` 以 `login_token:<jti>` 是否存在判定自包含令牌有效，PAT 则以 `pat_tokens:<jti>` 判定。

因此内置 provider 的假设与项目令牌模型不匹配。本设计改用自研 provider，复用 SAS 的请求转换器与客户端认证，但按项目自己的会话/PAT 规则校验主体并签发令牌。

## Goals / Non-Goals

**Goals:**

- 在标准 `/oauth2/token` 上提供 RFC 8693 token exchange，调用方使用 SAS 客户端认证。
- 派生令牌限定 `aud`、收窄 `scope`、带 `act`，并与来源会话/PAT 共享撤销。
- 7 个原始 JWT 转发点全部切换为派生令牌，交换失败即失败关闭。
- 不改网关、CLI、公开登录流程；存量令牌保持兼容。

**Non-Goals:**

- 不把 token exchange 的客户端认证升级为 mTLS / `tls_client_auth`（本变更使用 client secret，切换点保留）。
- 不做交换结果缓存。
- 不要求存量无 `aud` 令牌立即失效（渐进收紧）。
- 不通过交换签发刷新令牌、ID 令牌或设备码令牌。
- 不新增权限模型或调整既有权限码。

## Decisions

### 1. 自研 provider，复用 SAS 转换器与客户端认证

在 `authorizationServerFilterChain` 的 token endpoint 上注册：

- `org.springframework.security.oauth2.server.authorization.web.authentication.OAuth2TokenExchangeAuthenticationConverter`（SAS 自带，解析 `grant_type`、`subject_token`、`audience`、`scope` 等参数）；
- 自研 `TokenExchangeAuthenticationProvider`，`supports(OAuth2TokenExchangeAuthenticationToken.class)`，从 grant 认证对象取出已认证客户端、主体令牌与请求参数。

调用方以 `client_secret_basic` 登记为机密客户端，授权类型只包含 `TOKEN_EXCHANGE`。客户端身份来自 SAS 的客户端认证结果，MUST NOT 信任请求头。

**为什么不直接用内置 provider**：它要求主体令牌在 `OAuth2AuthorizationService` 中有授权记录；PAT 没有记录，门户令牌的记录只在处理请求的认证实例内存中，多实例会随机失败。自研 provider 用 Redis 会话 / `pat_tokens:<jti>` 判定主体，天然支持 PAT 与多实例。

**为什么不用内部私有端点**：私有端点会形成第二条令牌签发路径，且无法复用 SAS 的客户端认证与标准错误语义。

**响应**：返回 `OAuth2AccessTokenAuthenticationToken`，在 additional parameters 中带 `issued_token_type=urn:ietf:params:oauth:token-type:access_token`，由 SAS 默认成功处理器合并进标准 token 响应；不签发刷新令牌。

### 2. 派生令牌复用主体 `jti`，短有效期独立校验

派生令牌声明：

| 声明 | 取值 |
|---|---|
| `jti` | 与主体令牌相同（门户令牌 = 授权记录 ID / 会话 ID；PAT = PAT 记录 ID） |
| `sub` / `userId` / `username` / `nickname` / `deptId` | 与主体相同 |
| `roles` | 与主体相同（数据权限快照接口会回显角色） |
| `permissions` | 主体有效权限 ∩ 请求 scope |
| `scope` | 实际授予的权限集合（便于调用方与审计读取） |
| `aud` | 请求的受众，如 `iboot-system` |
| `act` | 调用方客户端标识，形如 `{"sub": "iboot-ai"}` |
| `pat` / `scopes` | PAT 主体时保留既有声明，供既有 PAT 校验与 scope 过滤复用 |
| `sid` | 门户主体时保留会话 ID |
| `exp` | `now + 交换有效期`，默认 5 分钟；PAT 主体再按 PAT 自身 `exp` 截断。门户令牌按共享会话有效期，不按 JWT 自身 `exp` 截断，与资源端语义一致 |

复用 `jti` 让资源端现有的会话撤销与 PAT 撤销判定直接生效，不新增 Redis 键，也不改动在线名单。代价是派生令牌与来源令牌共享 `jti`，审计上必须靠 `act` / `aud` 区分；运行审计与日志记录这两个声明。

`JwtAuthenticationFilter` 需要增加一条规则：令牌带 `act`（派生令牌）时校验自身 `exp`；普通自包含令牌继续沿用「会话滑动续期决定有效期」的既有语义，避免改变门户与 CLI 的会话行为。

### 3. scope 就是权限码，取交集且不部分签发

交换请求的 `scope` 是以空格分隔的权限码（如 `user:list job:list`），不是另造一套 `read/write` 词汇。主体有效权限：

- 门户令牌：`permissions` 声明；
- PAT：`permissions ∩ pat_scopes`（与 `JwtAuthenticationFilter.authenticatePat` 一致）。

请求 scope 中任一权限码主体不具备或不认识时整笔拒绝（`invalid_scope`），不与签发部分权限。省略 `scope` 表示不带任何功能权限，适用于只要求登录态的数据权限查询接口。

### 4. 受众是稳定的服务名，资源端只对派生令牌校验

受众取值使用 Nacos 服务名（`iboot-system`、`iboot-monitor`、`iboot-file`、`iboot-job`）。认证服务为每个调用方配置允许的受众集合；资源服务通过 `iboot.security.audience`（默认 `spring.application.name`）声明自己的标识。

`JwtTokenVerifier` 只对带 `act` 的派生令牌校验受众：`aud` 必须包含本服务标识，否则按认证失败处理。授权服务器会给登录令牌写入客户端受众（如 `iboot-portal`），因此未带 `act` 的存量令牌不参与受众校验，避免一次性打断全部既有调用；派生令牌仍不能跨服务重放。

### 5. 内核 `TokenExchangeClient` 统一封装，调用点显式声明受众与 scope

新增 `iboot-kernel` 自动配置（`iboot.security.token-exchange.enabled`，默认关闭以保护测试切片）：

- 使用 `@LoadBalanced` 的 `RestClient`，走现有 `iboot` SSL bundle，按服务名访问 `iboot-auth`；
- 使用 `client_secret_basic` 调用 `/oauth2/token`；
- 对调用方暴露 `exchange(subjectToken, audience, scopes)`，返回派生令牌字符串；
- 任何失败（认证服务不可达、4xx/5xx、响应不可解析）统一抛 `TokenExchangeException`，由调用点转换为下游不可用错误。

不做令牌缓存：派生令牌只在一次下游调用内使用，避免在实例内存中长期滞留。若后续 p95 延迟不可接受，再加入以 `(jti, audience, scope)` 为键、不超过 30 秒或派生令牌剩余有效期的短缓存。

调用点替换清单：

| 模块 | 调用点 | 目标受众 | 请求 scope |
|---|---|---|---|
| `iboot-ai` | `AdminApiClient` 用户查询 | `iboot-system` | `user:list` |
| `iboot-ai` | `AdminApiClient` 登录日志查询 | `iboot-monitor` | `loginlog:list` |
| `iboot-ai` | `JobApiClient` 备份摘要/记录 | `iboot-job` | `backup:record:list` |
| `iboot-ai` | `PermissionScopeClient` | `iboot-system` | 空（只要求登录态） |
| `iboot-ai` | `AdminOrgSnapshotClient` | `iboot-system` | `user:list`、`dept:list`、`menu:list`、`role:list`、`role:query` |
| `iboot-file` | `PermissionScopeClient` | `iboot-system` | 空 |
| `iboot-job` | `PermissionScopeClient` | `iboot-system` | 空 |
| `iboot-monitor` | `PermissionScopeClient` | `iboot-system` | 空 |

具体权限码在实施时以目标接口的 `@PreAuthorize` 为准，并由契约测试固定。

### 6. 配置与密钥

认证服务新增 `iboot.auth.server.token-exchange.clients`：

```yaml
iboot:
  auth:
    server:
      token-exchange:
        access-token-minutes: 5
        clients:
          iboot-ai:
            secret: ${IBOOT_AI_TOKEN_EXCHANGE_SECRET:}
            audiences: [iboot-system, iboot-monitor, iboot-job]
          iboot-file:
            secret: ${IBOOT_FILE_TOKEN_EXCHANGE_SECRET:}
            audiences: [iboot-system]
```

- secret 为空时不注册该客户端，交换请求失败关闭并在启动日志给出可辨识提示；
- secret 只加载到内存，MUST NOT 写入日志、响应或数据库；
- 本地开发值放根 `.env`，模板写入 `.env.example`；Docker 与 `dev-init.sh` 按服务注入；
- 生产后续切换到 K8s Secret / KMS，并可按 S1 后续项升级为 `tls_client_auth`。

### 7. 审计与指标

认证服务记录每次交换的调用方、主体用户、受众、请求 scope、结果与失败原因，不记录任何令牌或密钥。新增 Micrometer 计数器 `iboot_token_exchange_total{caller,audience,result}`，并入现有 Prometheus/Grafana；失败率异常可由既有告警规则覆盖。

## Risks / Trade-offs

- **认证服务成为用户态下游调用的运行时依赖** → 交换失败即失败关闭，不静默回退；监控交换失败率与认证服务可用性，必要时再评估短缓存。
- **复用 `jti` 使派生令牌与来源令牌在审计上不易区分** → 强制记录 `act` 与 `aud`；运行审计与交换审计都带上这两个声明。
- **给 `JwtAuthenticationFilter` 增加派生令牌的 `exp` 校验会触碰所有服务** → 仅对带 `act` 的令牌生效，并为普通令牌、PAT 与旧令牌补回归。
- **client secret 仍是共享密钥** → 仅用于服务端到服务端，随 `.env` / K8s Secret 管理；后续可切 `tls_client_auth`，不影响协议与调用点。
- **令牌端点经网关公开** → 交换仍要求有效客户端凭据与有效主体令牌；派生令牌受众/权限受限。后续可将交换限制在集群内 mTLS 通道。
- **PAT 派生令牌仍走 `authenticatePat`，每次下游调用会刷新 PAT 最近使用时间** → 属既有行为，可接受；不改变 PAT 的撤销与过期语义。

## Migration Plan

1. 认证服务增加 provider、客户端登记与配置，调用点保持不变；用集成测试验证交换成功、失败与受众/scope 越界。
2. 内核增加受众校验（缺 `aud` 放行）与 `TokenExchangeClient`（默认关闭）；补普通令牌回归。
3. 按服务逐个切换调用点并打开开关：先 `iboot-ai`，再 `iboot-file` / `iboot-job` / `iboot-monitor`；每个服务切换后跑契约测试与本地冒烟。
4. 更新 `.env.example`、`docker/`、`scripts/dev-init.sh`、文档与 ROADMAP。

回滚：交换端点和受众校验向后兼容，可留在现网；回滚点是各调用方服务镜像。关闭开关会直接导致依赖交换的调用失败（按设计失败关闭），因此回滚应同时回退服务镜像，而不是只关开关。

## Open Questions

- 是否需要在本地开发之外提供交换结果短缓存，取决于接入后的 p95 延迟数据，可在不改变协议与调用点的前提下后补。
