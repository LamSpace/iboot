# Proposal

## Why

A4a 已把「Agent → 业务服务」做成受控工具端点，但「业务服务 → Agent」仍是空白：审批通过/驳回、任务执行分析等用户在场的关键节点，无法声明式地调用智能体。A4 的验收要求「审批/任务可声明式调用 Agent」，当前只完成了单向的一半。

A4b-1 在不引入服务账号的前提下补上反向链路：审批与任务在用户操作成功后，以**发起人的用户身份**异步触发只读智能体；定时任务等无用户令牌的场景明确留到 A4b-2 单独设计。

## What Changes

- 在 `iboot-ai` 增加声明式触发能力：
  - 触发定义（事件 → Agent、Prompt 模板、所需权限、启停）集中在 `iboot-ai` 配置，调用方只能上报事件与业务变量，不能指定 Agent 或拼接 Prompt；
  - 新增集群内端点 `POST /internal/agent-triggers/runs`，保留 JWT 与 `@PreAuthorize`，由服务间授权只允许 `iboot-workflow`、`iboot-job` 调用，网关不路由；
  - 触发运行只允许只读工具；含写工具的 Agent 在启动前拒绝，避免异步运行卡在无人确认的 `PENDING_APPROVAL`；
  - 新增 `ai_agent_trigger_run` 表，以 `event_id` 唯一约束保证幂等；运行异步执行，结果可按来源与业务引用查询；
  - 触发失败（AI 不可用、换令牌失败、配额不足、会话撤销）不影响原业务事务，只记录运行状态与指标。
- 在 `iboot-auth` 支持链式令牌交换：
  - 允许受信任调用方把带 `act` 的派生令牌再次作为 `subject_token`，校验签名、会话/PAT 撤销与调用方白名单，不再要求受众包含授权服务器；
  - 保留嵌套 `act` 调用链，记录「谁委托了谁」；
  - 为 `iboot-workflow` 登记交换客户端（受众 `iboot-ai`），为 `iboot-job` 增加 `iboot-ai` 受众，并把 `iboot-workflow` 加入 `/oauth2/token` 的服务间调用方。
- 在 `iboot-workflow` 增加触发客户端与生命周期钩子：
  - 提交、审批通过、驳回成功后，按配置把事件与业务变量发给 `iboot-ai`；
  - 钩子只放在公开 Controller，A4a 的内部工具 Controller 不触发，避免 Agent 调用审批工具时形成递归。
- 在 `iboot-job` 增加「分析最近一次执行」动作与触发客户端：
  - 拥有 `job:log` 权限的用户可请求分析指定任务最近一次执行；任务服务把任务与日志引用作为变量上报，Agent 通过既有 `query_job_logs` 只读工具取数；
  - 定时触发、任务完成后的自动分析不在本变更内。
- 配置与回归：
  - `iboot-ai` 增加 `/internal/agent-triggers/**` 的服务间授权规则；
  - 网关回归覆盖 `/internal/agent-triggers/**` 不被外部路由；
  - 双语文档、OpenSpec 规格与指标说明同步。

## Capabilities

### New Capabilities

- `ai-agent-triggers`: 业务服务在用户在场时声明式触发智能体的契约：触发定义归属、用户委托身份、只读约束、异步与幂等、失败隔离、审计与结果查询。

### Modified Capabilities

- `ai-agent`: 区分交互式流式运行与服务发起的异步触发运行；触发运行以持久化记录与查询接口交付结果，不要求调用方保持 SSE 连接。
- `token-exchange`: 允许派生令牌作为 `subject_token` 进行受控链式交换，保留 `act` 调用链，并限制可发起链式交换的调用方。
- `service-authorization`: 为 `/internal/agent-triggers/**` 增加显式调用方列表，只允许 `iboot-workflow` 与 `iboot-job`。
- `api-gateway`: 内部端点不进入外部路由的要求覆盖 `/internal/agent-triggers/**`，并纳入网关回归。

## Impact

- 代码：`iboot-ai`（触发定义、端点、服务、仓储、指标）、`iboot-auth`（链式交换、交换客户端）、`iboot-workflow`（触发客户端与 Controller 钩子）、`iboot-job`（分析动作与触发客户端）、`iboot-kernel`（共享事件常量/客户端）、`iboot-db-init`（新表迁移）、`iboot-gateway`（路由回归测试）。
- 配置：`iboot.security.token-exchange.clients`、`/oauth2/token` 调用方、`iboot.security.service-authorization.extra-rules`、`iboot.ai.agent.triggers.*`、工作流/调度服务的 `agent-trigger` 与令牌交换配置、`.env.example`、`dev-init.sh`、Compose。
- 数据：新增 `ai_agent_trigger_run` 表；不修改既有业务表。
- 不新增权限码、菜单或前端页面；触发结果先通过查询接口提供，UI 后续再接。
- 明确不包含：定时任务/无用户令牌场景（A4b-2）、写工具触发、触发结果的站内通知、服务账号或系统账号。
