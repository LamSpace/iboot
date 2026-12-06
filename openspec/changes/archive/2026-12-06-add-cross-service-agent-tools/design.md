# Design

## Context

现有 Agent 工具（查询用户、查询登录日志、查询备份概览、触发备份）由 `iboot-ai` 直接调用各服务的公开 `/api/**`；这些路径都经网关对外路由，且审批与任务尚未进入工具面。平台已有两类可复用基座：

- `/internal/**` 内部端点范式：不经网关、按客户端证书身份做路径级授权、失败关闭（如 `/internal/leave/quota/**`）。
- RFC 8693 令牌交换：业务服务以调用者身份换取限定受众与权限的派生令牌；`iboot-ai` 已登记为交换客户端。

约束：`ai-agent` 规格禁止使用服务账号或原始令牌代替用户调用下游；服务间授权默认关闭以保护单元测试，Docker 全栈与 dev-init 显式开启。

## Goals / Non-Goals

**Goals:**

- 让审批与任务能力以只读/可写工具进入 Agent，写操作仍停在确认。
- 所有工具调用走 `/internal/agent-tools/**`，公开 `/api/**` 不再作为工具下游。
- 用户身份、受众、权限与数据范围由提供方校验；AI 不复制鉴权逻辑。
- 网关、服务间授权、JWT 三层各自可验证，失败关闭且可回归。

**Non-Goals:**

- 不实现 A4b（审批/任务反向声明式调用 Agent）。
- 不新增 MCP 端点、不把工具暴露给外部 MCP 客户端。
- 不新增权限码、菜单、数据库表或前端页面。
- 不改变审批、任务、备份、用户与登录日志的公开 API 行为。

## Decisions

### D1：独立内部控制器，不复用公开 Controller

每个服务新增 `InternalAgentToolController`，路径固定在 `/internal/agent-tools/<domain>/**`，以 `@Hidden` 排除公开文档。内部控制器只做参数收窄、权限声明与调用应用服务，不复制业务逻辑。

- 备选：让 AI 继续调用公开 `/api/**`。否决，违反「工具端点不进网关外部路由」，且 UI 契约变化会直接破坏工具。
- 备选：在公开 Controller 上加内部分支。否决，路径仍会被网关匹配，且职责混杂。

### D2：JWT + 提供方 `@PreAuthorize`，不用共享密钥

内部工具端点保留 JWT 过滤器，使用显式方法级授权，权限强度不低于公开接口；AI 以用户派生令牌调用。共享密钥只用于没有用户上下文的内部流程（如额度扣减），不用于工具。

- 备选：复用 `X-Internal-Token`。否决，无法表达用户身份与权限，等于服务账号调用。
- 备选：在 AI 侧解析并传递用户 ID 头。否决，身份可伪造，且违反 `ai-agent` 规格。

### D3：mTLS 服务授权只允许 `iboot-ai`

在四个提供方的 `extra-rules` 中增加 `/internal/agent-tools/**` → `["iboot-ai"]`。网关不路由 `/internal/**`，因此外部不可达；服务授权在启用时进一步限制调用方证书。两者是独立防线，任一缺失仍有 JWT 权限兜底。

- 备选：只靠网络策略。否决，本地与 Compose 的隔离强度不足，且无法在单元/集成测试中断言。
- 备选：只靠 JWT。否决，无法阻止其他服务复用同一用户令牌横向调用。

### D4：收窄 system 的 `/internal/**` 白名单

`iboot-system` 当前把 `/internal/**` 整体列入免鉴权白名单。新工具端点需要 JWT，因此把白名单收窄为 `/internal/leave/quota/**`，其余 `/internal/**` 回到 JWT 语义。`iboot-notify` 的 `/internal/**` 不动（本次不新增其工具端点）。

- 备选：把工具端点放到 `/agent-tools/**` 以避开白名单。否决，破坏内部端点命名约定。
- 备选：在控制器内手工验 JWT。否决，重复安全实现且易漏。

### D5：沿用现有令牌交换，只扩受众

`iboot-ai` 的交换客户端已有 `iboot-system`、`iboot-monitor`、`iboot-job` 受众；本次只增加 `iboot-workflow`。审批工具请求 `approval:approve`，任务工具请求 `job:list` / `job:log` / `job:run`，既有工具保持原 scope。交换服务端继续做权限交集，AI 不自行放宽。

- 备选：新增服务账号或 client credentials。否决，超出 A4a 且与 `ai-agent` 规格冲突。
- 备选：把原始用户令牌透传给下游。否决，违反规格且扩大令牌泄露面。

### D6：工具清单与读写分级

新增 7 个工具，既有 4 个工具迁移路径但保留名称、权限与确认语义：

| 工具 | 类型 | 权限 | 下游 |
|---|---|---|---|
| `query_approval_todo` | 只读 | `approval:approve` | workflow |
| `query_approval_detail` | 只读 | `approval:approve` | workflow |
| `approve_leave` | 写 | `approval:approve` | workflow |
| `reject_leave` | 写 | `approval:approve` | workflow |
| `query_jobs` | 只读 | `job:list` | job |
| `query_job_logs` | 只读 | `job:log` | job |
| `run_job` | 写 | `job:run` | job |

- 工具名保持稳定，避免已配置的智能体白名单失效。
- 写工具完全复用 `PendingAction` / `ApprovalGrant`，下游写端点仍有 `@PreAuthorize`。
- 内部端点返回普通 `Result`，不套 CloudEvents；内部路径不匹配响应包装器的 `/api/**` 条件。

### D7：失败映射与不回退

AI 客户端只认内部路径。HTTP 401 → 登录态失效，403 → 无权限，404/超时 → 下游不可用；统一映射为可辨识的 `ToolOutcome.failed`，不重试公开接口。

- 备选：失败后回退公开 `/api/**`。否决，会让「工具端点不暴露」在故障时失效，并掩盖部署错误。

### D8：审计与指标

AI 侧沿用运行轨迹（工具名、参数摘要、结果摘要、确认决策）与现有工具指标；提供方写端点加 `@Log`，标题带「智能体工具」前缀，便于与人工操作区分。不新增指标或看板。

- 备选：新增专用审计表。否决，现有运行轨迹与操作日志已足够，A4a 不引入新存储。

## Risks / Trade-offs

- [内部控制器与公开控制器出现重复查询逻辑] → 内部控制器只调用应用服务；用户列表若逻辑仍在公开 Controller，先把查询组装下沉到应用服务，公开接口行为不变。
- [本地 service-authorization 默认关闭，内部端点可被同机进程直接访问] → 与现有 `/internal/leave/quota/**` 一致；文档明确全栈/生产开启 mTLS 与 service-authorization，网关不路由作为第二道防线。
- [mTLS 场景的集成测试成本高] → 单元/切片测试覆盖 JWT、权限、路径与工具行为；服务授权用配置与策略测试覆盖，全栈验证放在 Compose 回归。
- [审批通过会触发额度扣减与 Seata 事务，AI 确认后失败会留下未完成业务] → 下游保持原有事务语义并返回明确错误；AI 将失败写入运行轨迹，不自动重试写操作。
- [工具数量增加导致模型选择准确率下降] → 只在需要时把新工具加入智能体白名单；评测集增加审批/任务的工具选择与确认硬门禁用例。
- [内部路径命名与现有 `/internal/**` 规则冲突] → 统一前缀 `/internal/agent-tools/**`，并在 service-authorization 中显式先于通用规则匹配。

## Migration Plan

1. 先发布提供方：内部端点、白名单收窄、服务授权规则；此时公开接口与旧工具不受影响。
2. 发布认证服务：为 `iboot-ai` 增加 `iboot-workflow` 受众。
3. 发布 `iboot-ai`：新增审批/任务工具，既有 4 个工具切到内部路径。
4. 回归：网关 404、无权限 403、写操作确认、全栈与双语文档检查。
5. 回滚：AI 可回滚到上一版本（旧路径仍存在）；提供方内部端点可保留，不影响公开 API。认证受众为增量配置，回滚无副作用。

## Open Questions

无。A4b 的身份模型不在本次范围，另行评估。
