# Proposal

## Why

A4b-2 要让定时任务在没有用户请求的情况下触发只读智能体，但现有触发链路从入口到下游工具都依赖用户令牌。A4b-1 已明确否决“固定 PAT / 系统账号伪装成用户”的做法，因此需要先建立一等公民的内部服务身份，而不是让业务代码缓存或伪造用户凭证。先把身份模型单独落地，才能在不扩大 auth 风险的前提下实现任务失败自动分析。

## What Changes

- 认证服务为内部服务增加 OAuth2 `client_credentials` 授权类型，按客户端配置允许的 scope、受众与短有效期签发服务令牌。
- 服务令牌声明使用 `sub=service:<clientId>`、`typ=service`、`client_id`、`uid=0`、`permissions` 与 `aud`，不写在线会话、不进入在线用户列表。
- 内核 JWT 过滤器识别服务令牌：跳过用户会话查找，建立 `principalType=service` 的认证上下文；用户面向的 `/api/**` 仍只接受用户令牌。
- 令牌交换支持服务令牌作为主体：派生令牌保留服务主体、收窄 scope、写入 `act` 调用链，不产生用户身份。
- 新增内核 `ServiceTokenClient`，供 `iboot-job` 等内部服务以现有客户端密钥获取短生命周期服务令牌，不引入长期 bearer 凭证。
- 服务令牌的签发、使用与拒绝进入现有审计与指标；日志不记录令牌原文或客户端密钥。
- 不新增数据库表或用户记录；系统身份以 `principalType=service` 与 `principalId=<clientId>` 表达。

## Capabilities

### New Capabilities

- `service-principal`: 内部服务身份的签发、声明、校验、权限范围与撤销边界。

### Modified Capabilities

- `token-exchange`: 支持服务令牌作为交换主体，并定义派生服务令牌的受众、scope、`act` 链与失败关闭语义。

## Impact

- `iboot-auth`：RegisteredClient 授权类型、令牌定制器、服务客户端配置、签发审计。
- `iboot-kernel`：JWT 验签与过滤器、`SecurityUtils` 主体类型、令牌交换主体解析、`ServiceTokenClient`。
- 所有 Servlet 资源服务：共享过滤器识别 `typ=service`，且不得把服务令牌当作普通用户令牌放行。
- `iboot-job`：后续 A4b-2b 将使用 `ServiceTokenClient` 触发智能体；本变更只提供客户端能力与安全边界。
- 配置与文档：新增服务客户端 scope/audience/TTL 配置项；补充服务主体安全说明与回归用例。
- 无数据库迁移；不改变现有门户、PAT、刷新令牌与用户链式交换行为。
