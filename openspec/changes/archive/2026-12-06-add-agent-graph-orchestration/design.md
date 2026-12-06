# Design

## Context

A3 的运行时 spike 已归档，结论见 [docs/zh/spike/agent-graph-runtime-report.md](<../../../../docs/zh/spike/agent-graph-runtime-report.md>)：
AgentScope Java 2.0.1 没有 graph / pipeline / workflow API；轻量图执行器通过暂停/恢复、检查点、重试与确定性回放；
现有 `AgentRunService.confirm` 是终态路径，不会恢复图。

现有 AI 运行链路：

- `AgentRunService` 创建一次 `ai_agent_run`，用 `AgentRuntime`（`AgentScopeRuntime` + `ReActAgent`）执行并流式映射事件；
  写工具通过 `PendingAction` 停在 `PENDING_APPROVAL`，`confirm` 认领后执行并结束运行。
- `AgentTool` / `AgentToolRegistry` 统一工具契约、权限、只读分级与结果裁剪；`AgentContext` 携带身份、令牌、权限与一次性 `ApprovalGrant`。
- `ai_agent_run` 保存运行状态、待确认动作、步骤轨迹与 token 用量；`AgentRepository` 用条件 UPDATE 做原子 claim。
- `AiProperties.Agent` 已有 `enabled`、`maxSteps`、`approvalTtlSeconds` 等配置；`AiMetrics` 已记录运行、工具与确认指标。
- `AiExceptionHandler` 已把 `AgentNotFoundException` 映射为 404、`AgentRunConflictException` 为 409、`AgentRunExpiredException` 为 410。

## Goals / Non-Goals

**Goals:**

- 把 spike 的轻量图执行器落成生产实现：Java DSL 图定义、工具节点与 Agent 节点、顺序执行、检查点、暂停/恢复、重试与确定性回放。
- 复用现有 `AgentTool`、`AgentToolRegistry`、`AgentContext`、`ApprovalGrant`、`AgentRuntime`、`AgentRunService` 与配额/审计/指标。
- 图运行 API 具备登录态、`ai:agent:use` 权限、用户隔离与可辨识错误码。
- 图运行状态可跨请求恢复；服务重启后已暂停的图仍可确认并继续。
- 不改变普通智能体运行的既有行为。

**Non-Goals:**

- 不做图定义数据库、管理 API 或门户页面；图由代码注册。
- 不做并行分支、join、循环、子图、条件跳转；v1 每个节点至多一条出边。
- 不做 A4 跨服务 Agent 化、MCP 专用图节点、A6 知识编译。
- 不做嵌套写操作确认：Agent 节点 v1 只允许只读工具。
- 不做图运行的 SSE/WebSocket 流；v1 用异步执行 + 查询轮询。
- 不新增权限码、菜单、中间件或运行时依赖。

## Decisions

### 1. Java DSL 与代码注册表

新增 `AgentGraphDefinition`（名称、描述、入口、节点列表、边映射）与 `AgentGraphNode`（名称、类型 `TOOL` / `AGENT`、工具名或 Agent ID、固定参数、`retryable` 标记）。图定义由 `@Configuration` 中的 `@Bean` 提供，`AgentGraphRegistry` 在启动时收集并校验：

- 名称唯一、入口存在、边只指向已登记节点、每个节点至多一条出边、无环、节点数不超过 `max-nodes`。
- 非法定义在启动时失败，不进入运行期；注册表只读，运行期不修改定义。
- 图定义在运行开始时复制为快照；定义 Bean 的后续变更只影响新运行。

选择 Java DSL 而不是数据库定义：A3 的判据是运行时能力，不是管理面；代码定义让图与编译器一起审查，避免为 v1 引入迁移、权限、校验与版本管理。数据库定义与门户页面留到有真实运营需求时另起变更。

### 2. 节点模型：工具节点 + Agent 节点，Agent 节点只读

- **工具节点**：按 DSL 中的固定参数调用一个已注册 `AgentTool`。只读工具直接执行；写工具返回待确认，由图级确认路径执行。
- **Agent 节点**：按 DSL 中的 Agent ID 解析一次 `AgentDefinition`，校验其工具白名单全部存在且 `readOnly()==true`，然后通过 `AgentRunService` 的新重载执行；消息由“图输入 + 前序节点输出”组成，不引入模板语言。
- **输出传递**：工具节点输出经 `ToolResultTrimmer` 裁剪；Agent 节点输出为最终助手文本；节点输出写入检查点，最后一个节点的输出作为图运行输出。
- **写操作边界**：Agent 节点不允许写工具；写操作只能放在工具节点，由用户在图级确认中点一次。这样避免“图确认 + Agent 内确认”两层嵌套，保持一次性授权语义。

选择 Agent 节点而不是只做工具节点：A3 需要表达多步推理；复用现有 `AgentRuntime` 可以不在图执行器里重造 ReAct 循环。选择只读限制：现有 `AgentRunService.confirm` 是终态路径，嵌套写确认需要更复杂的恢复协议，超出 v1。

### 3. 独立图运行表与检查点

新增 Flyway `V24__ai_agent_graph.sql`：

| 列 | 说明 |
|---|---|
| `id` | 自增主键 |
| `graph_name` | 注册图中的名称 |
| `user_id` | 发起用户 |
| `input_text` | 图输入文本，供暂停恢复后的 Agent 节点复用 |
| `status` | `RUNNING` / `PENDING_APPROVAL` / `EXECUTING` / `COMPLETED` / `REJECTED` / `EXPIRED` / `FAILED` |
| `current_node` | 当前节点；完成时为 `NULL` |
| `nodes_json` | 节点状态 JSON：类型、状态、尝试次数、输出摘要、子运行 ID、错误码 |
| `outputs_json` | 节点输出 JSON（裁剪后，受 `max-output-chars` 限制） |
| `pending_tool` | 待确认写工具名 |
| `pending_args_json` | 待确认参数 JSON |
| `pending_args_digest` | 参数 SHA-256 |
| `pending_expires_at` | 确认过期时间 |
| `max_attempts` | 本次运行的重试上限 |
| `error_code` | 失败原因码 |
| `create_time` / `update_time` / `finished_at` | 时间戳 |

索引：`idx_graph_run_user_time(user_id, create_time)`、`idx_graph_run_pending(status, pending_expires_at)`。
表所有者是 `iboot-ai`；`scripts/mysql-table-grants.tsv` 增加 `iboot_ai ai_agent_graph_run INSERT,UPDATE,DELETE`。

状态迁移：

```text
RUNNING -> PENDING_APPROVAL -> EXECUTING -> RUNNING -> COMPLETED
   |             |                 |            |
   |             |                 |            +-> FAILED
   |             |                 +-> FAILED
   |             +-> REJECTED / EXPIRED
   +-> COMPLETED / FAILED
```

确认使用条件 UPDATE 认领：`WHERE id=? AND user_id=? AND status='PENDING_APPROVAL'`；影响行数为 0 时返回冲突。
过期检查使用 `pending_expires_at <= NOW()`；`EXECUTING` 超过 `execution-timeout-seconds` 时，查询或确认将其标记为 `FAILED(execution_timeout)`，避免进程崩溃后永久卡住。

选择独立表而不是复用 `ai_agent_run`：图状态与单次 Agent 审计语义不同；独立表让状态机、索引与回滚边界清晰。Agent 节点仍各自写入 `ai_agent_run`，图运行保存子运行 ID，审计可关联。

### 4. 异步执行 + 查询轮询

图运行 API：

| 方法 | 路径 | 行为 | 权限 |
|---|---|---|---|
| `GET` | `/api/ai/agent/graphs` | 列出已注册图的名称、描述与节点数 | `ai:agent:use` |
| `POST` | `/api/ai/agent/graphs/{name}/runs` | 创建运行，提交执行任务，返回运行视图 | `ai:agent:use` |
| `GET` | `/api/ai/agent/graphs/runs/{runId}` | 查询运行视图（按用户隔离） | `ai:agent:use` |
| `POST` | `/api/ai/agent/graphs/runs/{runId}/confirm` | 批准/拒绝待确认动作；批准后提交恢复任务 | `ai:agent:use` |

- 启动与批准返回 `202 Accepted` 与当前视图；客户端轮询 `GET` 直到 `PENDING_APPROVAL` / `COMPLETED` / `FAILED`。
- 执行任务提交到虚拟线程 `TaskExecutor`；任务内 `run`/`resume` 是阻塞逻辑，Agent 节点用 `AgentRunService` 的流收集最终文本。
- 拒绝不提交任务，直接更新为 `REJECTED`。
- 查询/确认的错误复用现有异常类型：`AgentNotFoundException` 404、`AgentRunConflictException` 409、`AgentRunExpiredException` 410。
- 视图不返回待确认完整参数，只返回工具名、参数摘要与过期时间；节点明细返回状态、尝试次数、输出摘要与子运行 ID。

选择异步 + 轮询而不是同步 JSON：Agent 节点可能接近模型超时，同步 HTTP 容易触发网关超时；轮询也更贴合“暂停后跨请求恢复”的生命周期。选择轮询而不是 SSE：图运行是跨请求的有状态运行，SSE 连接断开不应取消运行；v1 不引入新的流式契约。

### 5. Agent 节点复用现有运行服务

给 `AgentRunService` 增加一个包内重载：接受已解析的 `AgentDefinition` 快照、会话 ID 与消息，跳过再次查库，但仍执行 `insertRun`、配额检查、事件映射、审计与指标。现有公共方法委托该重载，行为不变。

Agent 节点流程：

1. 解析并校验 Agent 定义：工具白名单中每个工具已注册且只读；否则节点以 `agent_write_blocked` / `tool_unavailable` 失败。
2. 用图输入与前序节点输出组成消息；会话 ID 为 `graph-<runId>-<node>`。
3. 调用 `AgentRunService` 重载并收集最终助手文本；子运行 ID 写入节点状态。
4. 若事件流出现 `PENDING_APPROVAL`（防御性检查），节点以 `agent_write_blocked` 失败，不执行工具。
5. token 用量由 `AgentRunService` 按现有配额与指标累计；图运行不重复计费。

### 6. 图级写操作确认

工具节点返回待确认时，执行器把工具名、参数 JSON、参数摘要与过期时间写入检查点，状态置为 `PENDING_APPROVAL`。批准路径：

1. 加载运行并校验归属；已过期则标记 `EXPIRED` 并返回 410。
2. 条件 UPDATE 认领为 `EXECUTING`；影响行数为 0 返回 409。
3. 从 `AgentToolRegistry` 找回工具；用 `ApprovalGrant(tool, digest)` 构造上下文并执行。
4. `OK`：节点完成，写入输出摘要/子输出，推进到下一节点并提交继续任务。
5. `DENIED`：`permission_denied`；`PENDING`：`approval_bypass`；`FAILED`：按节点 `retryable` 重试，超过上限则 `FAILED`。
6. 参数摘要不匹配、归属不符、重复确认或过期均不执行。

不调用 `AgentRunService.confirm`：它会把 `ai_agent_run` 直接结束，无法恢复图；图级确认复用同一套 `ApprovalGrant`、摘要与一次性认领语义，但由 `AgentGraphRunService` 拥有状态机。

### 7. 重试与完成节点不重复

- 节点级别 `retryable`；上限来自 `iboot.ai.graph.max-attempts`。
- 工具节点：`FAILED` 可重试；`DENIED` / `PENDING` 不可重试；写工具默认 `retryable=false`，只有工具具备幂等语义时才在 DSL 中标记可重试。
- Agent 节点：模型超时/可重试的模型错误可重试；配额、步数、权限错误不可重试；每次尝试都计入配额与指标。
- 已完成节点写入检查点后不再执行；恢复时从 `current_node` 继续。
- 重试不重新发起确认：批准后的执行在同一认领内重试；未确认的写节点不执行。

### 8. 审计、回放与可观测

- `nodes_json` 保存类型、状态、尝试次数、输出摘要、子运行 ID 与错误码；`outputs_json` 保存裁剪后的节点输出，受字符上限限制。
- 工具输出必须经过 `ToolResultTrimmer`；查询视图只返回摘要，不返回待确认原始参数。
- 图运行记录按用户隔离；他人运行按 404 处理。
- 回放是测试专用能力：`AgentGraphReplayHarness` 注入脚本化节点处理器，使用记录的输入/输出摘要重放，不调用真实模型或下游；确认/拒绝为硬门禁，产出 `target/agent-graph-eval-report.json`。
- `AiMetrics` 增加 `graphRun(outcome)`、`graphNode(type,status,duration)`、`graphRetry(node)`、`graphApproval(decision)`、`graphExecutionFailed(code)`。
- `docker/scripts/grafana/provisioning/dashboards/custom/iboot-ai-metrics-dashboard.json` 增加图运行、节点耗时、重试/确认三个面板（ID 15–17），保持现有面板不变。

### 9. 配置与降级

| 配置 | 默认值 | 说明 |
|---|---|---|
| `iboot.ai.agent.graph.enabled` | `false` | 总开关；关闭时图控制器不注册，普通智能体运行不受影响 |
| `iboot.ai.agent.graph.max-attempts` | `3` | 单节点最大尝试次数 |
| `iboot.ai.agent.graph.approval-ttl-seconds` | `300` | 待确认有效期 |
| `iboot.ai.agent.graph.max-nodes` | `16` | 单图最大节点数 |
| `iboot.ai.agent.graph.max-output-chars` | `4000` | 单节点输出进入检查点的字符上限 |
| `iboot.ai.agent.graph.execution-timeout-seconds` | `600` | EXECUTING 超时判定 |

现有 `iboot.ai.graph.*` 属于 Neo4j 知识图谱；图编排使用 `iboot.ai.agent.graph.*` 子前缀，避免配置与开关冲突。

图运行 API 只要求 `ai:agent:use`，不新增权限码或菜单；工具节点继续校验工具自身的权限码。功能开关关闭时控制器不存在，API 返回 404，符合“失败关闭”。

## Risks / Trade-offs

- [异步任务在进程崩溃时丢失，RUNNING 运行卡住] → `execution-timeout-seconds` 将过期的 RUNNING/EXECUTING 标记为 `FAILED`；v1 不做自动重跑，失败原因可辨识。
- [写工具非幂等时重试产生重复副作用] → 写节点默认 `retryable=false`；只有工具明确幂等时才允许重试；文档写明。
- [Agent 节点重试重复消耗 token] → 只重试可重试的模型错误；每次尝试计入配额与指标；上限受配置约束。
- [检查点保存节点输出，存在敏感数据风险] → 工具输出统一经 `ToolResultTrimmer`，检查点受字符上限；查询视图只返回摘要，不返回待确认参数。
- [`AgentRunService` 重载改变现有行为] → 现有公共方法委托重载，保持参数、事件与审计不变；补充回归测试。
- [图定义代码化导致修改需重新部署] → v1 接受；数据库定义与门户页面作为后续变更。
- [轮询带来额外请求] → 视图轻量、按运行 ID 查询；v1 不做长连接。
- [Agent 节点只读限制降低表达力] → 写操作放在图级工具节点，保持一次确认；后续需要嵌套确认时再扩展恢复协议。
- [Grafana JSON 手改出错] → 只追加面板并校验 JSON；不重排现有面板。

## Migration Plan

1. 执行 `iboot-db-init` 应用 `V24`，创建 `ai_agent_graph_run` 与索引，更新表授权。
2. 部署代码，保持 `iboot.ai.graph.enabled=false`；确认普通智能体运行、MCP、技能与知识库不受影响。
3. 在测试/开发环境打开开关，注册一个示例图，验证启动、暂停、确认、拒绝、过期、重试与回放。
4. 观察图运行指标与 Grafana 面板；确认无异常后再在生产环境启用。
5. 回滚：关闭 `iboot.ai.graph.enabled`，回退代码与门户（无门户变更）；保留 `ai_agent_graph_run` 表，不影响旧版本运行。

## Open Questions

（无。图定义、节点类型与检查点存储已在立项时确定；异步/轮询与 Agent 节点只读限制作为设计决策记录，不改变规格与任务边界。）
