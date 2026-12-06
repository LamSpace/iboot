# Design

## Context

见 `proposal.md - Why`。当前认证服务只登记了授权码客户端与令牌交换客户端，资源服务也假定访问令牌一定携带用户会话。A4b-1 的链式交换已经把“派生令牌作为主体”跑通，但派生令牌仍绑定用户会话；本变更需要补上一条完全独立于用户会话的服务主体路径。相关现状：

- `AuthorizationServerConfig.registeredClientRepository` 只为令牌交换客户端登记 `TOKEN_EXCHANGE`。
- `PortalTokenCustomizer` 只处理 `PortalUserPrincipal`，服务客户端没有声明注入点。
- `TokenExchangeSubjectResolver` 只接受门户会话令牌与 PAT，派生令牌分支仍要求 `act` 与短有效期。
- `JwtAuthenticationFilter` 对非派生令牌查找 `login_tokens` 或 `pat_tokens`，服务令牌没有对应命名空间。
- `SecurityUtils` 只暴露用户 ID/权限，没有主体类型。

## Goals / Non-Goals

**Goals:**

- 内部服务能以自身身份获取短生命周期服务令牌，不依赖用户令牌、PAT 或长期共享 bearer。
- 资源服务能稳定区分用户主体与服务主体，并只对服务主体开放明确受众的内部路径。
- 服务令牌可作为链式交换主体，派生令牌继续收窄 scope 并保留 `act` 调用链。
- 现有门户、PAT、刷新令牌与用户链式交换行为不变。

**Non-Goals:**

- 不实现 A4b-2b 的任务失败触发、冷却或结果展示。
- 不引入固定 PAT、系统用户行或把服务身份伪装成某个用户。
- 不替换 mTLS / SPIFFE 证书授权，也不实现 JWT-SVID。
- 不新增服务令牌的刷新机制、在线名单或会话管理。
- 不改变用户面向的 `/api/**` 访问模型。

## Decisions

### D1：使用 OAuth2 client_credentials，而不是固定 PAT 或缓存用户令牌

服务令牌由认证服务按 `client_credentials` 签发，复用现有客户端密钥。相比固定 PAT，它没有长期 bearer、可随客户端停用而失效；相比缓存任务创建人的令牌，它不依赖用户会话，也没有跨实例过期问题。A4b-1 已把固定 PAT 判定为“服务账号伪装”，本变更不重复该路径。

备选：
- mTLS / SPIFFE 直签服务令牌：安全边界更强，但需要新增认证端点与证书到令牌的映射，留给后续硬化；本设计的令牌格式可以保持不变。
- 缓存用户令牌：生命周期与跨实例语义复杂，否决。

### D2：服务主体使用 `typ=service` 与 `uid=0` 哨兵，不创建系统用户行

服务令牌声明固定为：

```
sub=service:<clientId>
typ=service
client_id=<clientId>
uid=0
permissions=[<allowed scopes>]
aud=<configured audience>
```

不新增 `sys_user` 行，避免系统身份出现在用户管理、在线列表与数据权限查询中。需要用户 ID 的现有接口（运行记录、配额）使用 `0` 作为系统保留值；需要区分“服务”与“用户”的地方读取 `principalType`，不读取 `uid` 的数值。

备选：创建 `agent-service` 系统用户。它可以让现有 `PermissionScopeClient` 与配额逻辑无改动，但会污染用户表、需要角色/数据范围种子，并让“服务身份”再次退化为用户身份，否决。

### D3：服务令牌不查会话，按受众与短有效期失败关闭

`JwtAuthenticationFilter` 在验签后按 `typ` 分流：

- 用户令牌：保持现有 `login_tokens` / `pat_tokens` 撤销检查。
- 服务令牌：跳过会话/PAT 查找，校验 `aud`、`exp`、`client_id` 与 `permissions`，建立 `principalType=service` 的认证上下文。
- 服务令牌 MUST NOT 访问 `/api/**`；资源服务在过滤器或授权规则中拒绝 `typ=service` 的用户路径。

服务令牌 TTL 默认 5 分钟，无 refresh token。撤销边界是“客户端停用/密钥轮换后新令牌立即失败，已签发令牌最迟在 TTL 后失效”。这比为服务令牌维护第三套 Redis 撤销名单更简单，也与短 TTL 的威胁模型匹配。

备选：为服务令牌写入 `service_tokens:<jti>`。它能让撤销立即生效，但增加共享存储写入与清理逻辑；首版不需要，若后续要求即时撤销再扩展。

### D4：令牌交换保留服务身份，不生成用户声明

`TokenExchangeSubjectResolver.resolve` 增加服务令牌分支：

- 验签后识别 `typ=service`，跳过会话/PAT 查找；
- 要求 `exp` 有效、`client_id` 已登记且客户端启用；
- `effectivePermissions` 取令牌 `permissions`；
- 派生令牌保留 `sub=service:<clientId>`、`typ=service`、`uid=0`，不写 `username`、`nickname`、`deptId`、`roles`；
- `act` 以调用方为最外层，保留既有链；
- 有效期不超过原服务令牌剩余时间与交换配置的较小值。

这样 `iboot-ai` 可以用 `iboot-job` 的服务令牌换取 `aud=iboot-job` 的只读派生令牌，而不会把用户身份带给下游。

备选：让 `iboot-job` 同时向 AI 提交一枚预先换好的 `aud=iboot-job` 令牌。它绕过了 AI 的 `act` 记录，且把面向 job 的完整服务权限交给 AI，范围过宽，否决。

### D5：内核提供 ServiceTokenClient，复用现有客户端配置

在 `iboot-kernel` 增加 `ServiceTokenClient`（或扩展现有令牌客户端）用于 `client_credentials` 请求：

- 复用 `TokenExchangeProperties` 的 clientId / clientSecret / authBaseUrl；
- 新增服务客户端配置（allowed scopes、audience、TTL），由认证服务读取；
- 失败必须抛 `ServiceTokenException`，不得回退到用户令牌、PAT 或匿名调用；
- 提供短超时与有界连接，调用方自行决定是否异步。

首版只接 `iboot-job`，但接口保持通用，后续服务可登记自己的 scope/audience。

### D6：认证服务登记与声明注入

`AuthorizationServerConfig` 为服务客户端增加 `CLIENT_CREDENTIALS` 授权类型与允许的 scope；`PortalTokenCustomizer` 增加 `CLIENT_CREDENTIALS` 分支，注入 `typ=service`、`client_id`、`uid=0`、`permissions` 与 `aud`，并跳过用户会话写入。服务令牌不进入 `login_tokens`、`online_token` 或 PAT 命名空间。

### D7：本变更不新增数据库迁移

服务令牌不落库。审计通过现有日志与指标完成；A4b-2b 如需记录主体类型，再由该变更增加 `ai_agent_trigger_run` 列。这样本变更可以独立部署、独立回滚。

## Risks / Trade-offs

- **令牌类型混淆导致服务令牌访问用户接口** → 过滤器显式拒绝 `typ=service` 的 `/api/**`；补充正反向测试；受众按服务收敛。
- **短 TTL 内无法即时撤销** → 文档登记最大撤销窗口；客户端停用后新令牌立即失败；高安全场景后续可加 `service_tokens:<jti>` 或缩短 TTL。
- **`uid=0` 被误当作超级管理员** → `uid=0` 只用于非空列占位；所有授权判断读取 `principalType` 与 `permissions`，不读取 `uid` 数值；增加“服务令牌无权限时 403”测试。
- **服务令牌被错误用于下游用户数据查询** → 首版只允许内部只读路径；A4b-2b 显式规定服务主体可访问的任务日志范围；补充受众与路径测试。
- **认证服务改动影响门户/PAT** → 服务令牌走独立分支，不改用户令牌路径；完整回归授权码、刷新、PAT、用户链式交换。
- **客户端密钥泄露** → 复用现有秘密管理；轮换后旧密钥新令牌失败；日志不记录密钥；服务令牌 TTL 限制暴露窗口。

## Migration Plan

1. 认证服务先发布：登记服务客户端与 `client_credentials`，但业务代码尚未使用，行为保持不变。
2. 内核与资源服务发布：过滤器识别 `typ=service`，用户令牌路径不变；服务令牌尚无生产者。
3. `iboot-job` 接入 `ServiceTokenClient` 由 A4b-2b 完成；本变更可单独合并。
4. 回滚：移除服务客户端登记或关闭 `client_credentials`；已签发服务令牌在 TTL 后失效，不影响用户令牌。

## Open Questions

- 服务令牌的指标命名与告警阈值可在实现时按现有 `iboot.*` 命名约定确定，不影响本设计或任务拆分。
