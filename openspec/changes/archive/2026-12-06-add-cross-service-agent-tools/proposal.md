# Proposal

## Why

A3 完成后，智能体已经能按图编排，但可调用的业务能力仍只覆盖用户、登录日志与备份；审批与任务能力没有进入 Agent 的工具面。同时，现有 4 个工具调用的都是网关已路由的公开 `/api/**`，不满足 A4「工具端点只在集群内可达，不进网关外部路由」的验收。

A4a 把「服务暴露受控 REST，`iboot-ai` 包成 `AgentTool`」落到可交付的一层：业务服务拥有并校验身份与权限，AI 只负责工具白名单与确认，工具端点不进入公网入口。

## What Changes

- 在 `iboot-system`、`iboot-monitor`、`iboot-job`、`iboot-workflow` 增加 `/internal/agent-tools/**` 受控 REST 端点：
  - 保留 JWT 认证与提供方 `@PreAuthorize` 权限校验，不复制鉴权逻辑；
  - 由 mTLS 服务授权只允许证书身份 `iboot-ai` 调用；
  - 不加入共享密钥白名单，不挂 CloudEvents 信封，不出现在 Swagger 公开文档。
- 在 `iboot-ai` 增加审批与任务工具，并把既有 4 个工具从公开 `/api/**` 迁到内部端点：
  - 审批只读：待办、详情；审批写：批准、驳回；
  - 任务只读：列表、执行日志；任务写：立即执行；
  - 既有工具：查询用户、查询登录日志、查询备份概览、触发备份。
- 写工具继续复用现有两段式确认；下游端点仍独立校验权限，确认被绕过时无法越权。
- 认证服务为 `iboot-ai` 交换客户端增加 `iboot-workflow` 受众；`iboot-job` 受众沿用。
- 收窄 `iboot-system` 的 `/internal/**` 白名单到实际使用共享密钥的 `/internal/leave/quota/**`，避免新工具端点绕过 JWT。
- 增加网关回归：`/internal/**` 不匹配任何外部路由。
- 不新增权限码、菜单、数据库表或前端页面；不实现 A4b（审批/任务反向调用 Agent）。

## Capabilities

### New Capabilities

- `ai-agent-tools`: 跨服务 Agent 工具端点的契约与治理：集群内可达、提供方鉴权、AI 工具白名单、读写分级、确认与审计的复用边界。

### Modified Capabilities

- `ai-agent`: 工具集从首批 3 个只读工具扩展到审批与任务的读写工具，且下游调用改走内部工具端点。
- `service-authorization`: 为 `/internal/agent-tools/**` 增加显式调用方规则，只允许 `iboot-ai`。
- `api-gateway`: 明确内部工具端点不进入外部路由，并纳入路由覆盖检查。

## Impact

- 代码：`iboot-ai`（工具、客户端、配置）、`iboot-system`、`iboot-monitor`、`iboot-job`、`iboot-workflow`（内部控制器与配置）、`iboot-auth`（交换客户端受众）、`iboot-gateway`（路由回归测试）。
- 配置：`iboot.security.service-authorization.extra-rules`、服务白名单、`iboot.ai.agent.*-base-url`、token exchange 受众。
- 无数据库迁移；无前端改动；无新增中间件或外部依赖。
- 文档：AI 工作台指南、后端配置、微服务边界、可观测性说明与双语文档需同步。
