# Proposal

## Why

B0–B6 已完成工作负载身份（mTLS / SPIFFE）、路径级授权与 OPA 决策，但「服务代表用户调用下游」仍是把用户的原始 JWT 原样转发。令牌的受众与权限无法收窄：被调服务拿到的令牌可以继续访问其他服务，一旦某个服务被攻破或日志泄露，影响半径不受控。S1 用 RFC 8693 Token Exchange 把这条路径收口为「认证服务签发、收窄 audience/scope、随来源会话撤销」的派生令牌。

## What Changes

- 认证服务在标准 `/oauth2/token` 端点支持 `grant_type=urn:ietf:params:oauth:grant-type:token-exchange`：复用 Spring Authorization Server 7.0.3 的请求转换器与客户端认证，自研 provider，以适配本项目自包含令牌、共享 Redis 会话与 PAT 模型。
- 每个调用方服务登记为机密客户端，配置「客户端 → 允许受众」白名单；只能为白名单内的下游服务换取令牌。
- 派生令牌携带 `aud`（目标服务）、`act`（调用方身份）、收窄后的权限集合与短有效期；复用来源会话/PAT 的 `jti` 以继承撤销，不新建在线会话。
- 资源服务新增受众校验：令牌带 `aud` 时必须匹配本服务，未带 `aud` 的存量令牌保持放行，渐进收紧。
- 内核新增 `TokenExchangeClient`：按 Nacos 服务名寻址认证服务、走现有 iboot SSL bundle，交换失败即失败关闭，**MUST NOT** 回退到原始 JWT 或匿名调用。
- 改造现有 7 个原始 JWT 转发点：`iboot-ai` 的管理端/调度/监控/权限范围/组织快照客户端，以及 `iboot-file`、`iboot-job`、`iboot-monitor` 的权限范围客户端。
- PAT 可作为主体令牌参与交换；派生令牌权限为 PAT 有效权限与请求 scope 的交集，PAT 撤销后派生令牌立即失效。
- 配置与密钥：每服务 client secret 走 `.env` / 环境变量，不入仓；本地默认值仅用于开发环境。
- 同步更新认证/服务间调用文档、契约与回归测试、`.env.example`、ROADMAP S1 状态。

## Capabilities

### New Capabilities

- `token-exchange`: 服务代表用户调用下游时的 RFC 8693 令牌交换：调用方认证与受众白名单、主体校验、audience/scope 收窄、派生令牌生命周期与撤销、失败关闭与审计。

### Modified Capabilities

- `auth-service`: 资源服务对带 `aud` 的令牌执行受众校验；派生令牌沿用来源会话/PAT 的撤销名单，登出或撤销后下一次请求即失效。
- `personal-access-token`: PAT 可作为令牌交换的主体令牌；派生令牌不得扩大 PAT 的权限或有效期，PAT 撤销必须让派生令牌立即失效。
- `ai-agent`: 智能体工具调用改为使用认证服务签发的派生令牌，不再转发用户原始访问令牌；仍以发起用户身份执行，不自行签发令牌。

## Impact

- 代码：`iboot-auth`（token exchange provider、客户端登记、配置）、`iboot-kernel`（受众校验、TokenExchangeClient 自动配置）、`iboot-ai`、`iboot-file`、`iboot-job`、`iboot-monitor`（替换原始 JWT 转发）。
- 接口：`/oauth2/token` 新增 token exchange grant；无新增网关外部路由，服务经 Nacos 直连认证服务。
- 配置：新增每服务 client id/secret 与「客户端 → 受众」白名单；`.env.example`、`docker/` 与 `scripts/dev-init.sh` 同步。
- 依赖：不新增中间件或客户端栈，复用 Spring Authorization Server 7.0.3 与现有 mTLS/Redis。
- 测试：交换成功/失败、受众不匹配、scope 越界、PAT 与门户会话撤销、认证服务不可用时的失败关闭。
- 文档：`docs/zh/23`、`docs/zh/27`、`README.md`、`ROADMAP.md`。
- 已知边界：本变更不引入 Token Exchange 客户端认证的 mTLS 切换（沿用 client secret），也不做令牌缓存；两者作为后续可选优化。
