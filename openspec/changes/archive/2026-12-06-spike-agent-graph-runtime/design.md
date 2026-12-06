# Design

## Context

A3 的运行时选型必须先回答“AgentScope 2.0.1 有没有图编排能力”。本地 2.0.1 制品给出的证据：

| 证据 | 结论 |
|---|---|
| `agentscope-bom-2.0.1.pom` 的模块清单 | core、harness、a2a、agui、chat-completions-web、agent-protocol、memory/rag/scheduler/redis/mysql/oss/cos/postgresql 扩展；**没有 graph / pipeline / workflow 模块** |
| `agentscope-core-2.0.1.jar` 包清单 | `agent`、`event`、`interruption`、`memory`、`message`、`middleware`、`model`、`permission`、`rag`、`shutdown`、`skill`、`state`、`tool`、`tracing`、`workspace` 等；**没有 graph 包** |
| `ReActAgent` 公共 API | `streamEvents`、`interrupt`、`saveAgentState`、`getStateStore`、`getAgentState`；提供单智能体 ReAct 循环与状态存取，不提供多节点图调度 |
| `AgentStateStore` / `MysqlAgentStateStore` | 按 session 存取 `AgentState`，是智能体会话状态，不是图级检查点 |
| `InterruptControl` / `PlanModeContextState` | 中断与 plan mode 状态；不是暂停/恢复图执行的持久化机制 |

现有生产链路：`AgentScopeRuntime` 每次运行新建 `ReActAgent`，把 `AgentToolRegistry` 中的工具注册到 `Toolkit`；`AgentRunService` 负责运行记录、写操作待确认、审计、配额与指标；`AgentRepository` 用 `JdbcTemplate` 读写 `ai_agent_run`；确定性回放由 `AgentEvaluationReplayTest` 用脚本化 `AgentRuntime` 驱动真实运行服务、工具与注册表完成，硬门禁不通过即失败。

## Goals / Non-Goals

**Goals:**

- 用可运行原型证明：3 节点图（只读 → 写操作待确认 → 汇总）能暂停、持久化、恢复、重试失败节点，并保持确定性回放。
- 判断 AgentScope 2.0.1 的现有原语能否降低图执行器的自研量；若不能，给出轻量图执行器的最小形态与集成点。
- 产出可复核的 Go / No-Go 与实施建议，报告进入 `docs/zh|en/spike/`，不改变生产行为。

**Non-Goals:**

- 不做图设计器、门户页面、图定义 CRUD。
- 不支持并行分支、join、循环、子图、跨运行长事务；v1 只验证单活动节点的顺序 DAG。
- 不做多智能体协作协议、A2A、Agent Card 注册、跨服务 Agent 化（A4）。
- 不修改 `ai_agent_run` 结构、服务配置、根 POM 或 `iboot-db-init` 迁移；生产状态存储方案只给建议。
- 不做模型质量评测；回放只验证执行序列与状态，不验证回答质量。

## Decisions

### 1. Spike 放在 `iboot-ai` 测试作用域，而不是独立 Maven 工程

候选位置：

- `iboot-ai/src/test/java/com/iboot/ai/infrastructure/agent/AgentGraphRuntimeSpikeTest.java`：直接复用现有 `AgentRunService`、`AgentTool`、`AgentRepository`、假模型工具与测试配置。
- `spike/agent-graph/` 独立工程：隔离彻底，但需要重复 Boot/AgentScope 装配，且无法验证与现有运行/确认/审计链路的集成。

选测试作用域。理由：本 spike 没有版本冲突需要隔离（AgentScope 已在 `iboot-ai`），核心问题恰恰是“图执行器能否嵌入现有运行链路”；测试类可随报告删除，不进入部署清单。MCP spike（`McpSseSpikeTest`）是同一项目的先例；分片 spike 用独立工程是因为 ShardingSphere 与 Boot 4 存在依赖冲突，与本例不同。

### 2. 原型图：3 节点、单活动节点、写操作停在既有确认点

```text
[read-only node] --ok--> [write node: pending approval] --approved--> [summary node]
                          |--rejected--> REJECTED
                          |--transient fail--> retry (max N) --> FAILED
```

- 只读节点调用一个只读 `AgentTool`（测试用桩），验证无副作用、无确认。
- 写节点调用一个可写 `AgentTool`（测试用桩），验证图执行器不直接执行写操作，而是复用 `AgentRunService` 的待确认动作、参数摘要与一次性授权。
- 汇总节点只根据前序节点输出生成确定性文本，验证节点输出的检查点与回放。
- 节点失败注入：写节点第一次抛可重试异常，第二次成功；验证已完成节点不重复执行、重试次数有上限。

### 3. 检查点模型先做“单 JSON 快照”，再评估是否需要拆表

原型用一份图运行快照：

```json
{
  "runId": 99,
  "status": "PENDING_APPROVAL",
  "currentNode": "write-backup",
  "nodes": {
    "read-users": {"status": "COMPLETED", "attempts": 1, "outputDigest": "..."},
    "write-backup": {"status": "PENDING_APPROVAL", "attempts": 1, "argsDigest": "..."}
  },
  "outputs": {"read-users": "..."}
}
```

持久化候选：

- **A. 复用 `ai_agent_run`**：把图快照写入 `steps_json` 或新增 `graph_state_json` 列。前者不需要迁移，但 `steps_json` 是审计轨迹，语义会被混用；后者需要迁移。
- **B. 测试专用表/文件**：原型阶段用测试专用表或 `JsonFileAgentStateStore` 验证快照可序列化、可跨实例恢复；不碰生产迁移。
- **C. 独立 `ai_agent_graph_run` / `ai_agent_graph_node` 表**：查询与恢复更清晰，但 v1 可能过度设计。

原型先用 B 证明“快照足以恢复”，并在报告中给出 A/B/C 的取舍建议；不在 spike 内做生产迁移。

### 4. 两个运行时候选按同一门禁矩阵比较

| 门禁 | 场景 | 通过标准 |
|---|---|---|
| G1 | AgentScope 2.0.1 图能力复核 | BOM、`dependency:tree`、jar 与官方文档一致：有图 API 则记录 API；无则明确“无” |
| G2 | 3 节点顺序执行 | 节点按边执行，输出与顺序符合预期 |
| G3 | 暂停与跨实例恢复 | 写节点停在待确认；新建执行器实例从快照恢复，已完成节点不重跑 |
| G4 | 确认 / 拒绝 / 过期 | 确认执行一次；拒绝不执行；过期不执行且状态可辨识 |
| G5 | 失败节点重试 | 可重试失败按上限重试；不可重试直接失败；已完成节点不重复 |
| G6 | 确定性回放 | 同一录制输入重放得到相同节点序列与输出；不调用真实模型 |
| G7 | 与现有链路集成 | 身份/权限/数据范围继承；审计步骤可查；配额与指标不被绕过 |
| G8 | 复杂度对比 | 记录 LOC、表/列、依赖、需要自研的调度/状态/重试代码量 |

候选：

- **A. AgentScope 2.0.1 + 自研图壳层**：用 `ReActAgent` 作为节点执行器，图调度、检查点、重试仍自研；评估 `AgentStateStore` 能否承载检查点、`InterruptControl` 能否承载暂停。
- **B. 轻量图执行器**：定义 `GraphDefinition`、`GraphNodeHandler`、`GraphRun` 快照与 `GraphExecutor`；节点执行器可以是 `AgentRuntime` 调用或 `AgentTool` 调用；状态用 JDBC/JSON；不依赖框架的图 API。
- **C. 单 ReActAgent + plan mode**：不作为图运行时候选；它无法表达节点级暂停/恢复/重试，最多作为单节点内部实现。原型只记录排除理由。

### 5. 决策规则

- 若 AgentScope 2.0.1 实际提供可用的图 API，且 G2–G7 全部通过、G8 的自研量明显更低：选 A。
- 若没有图 API，或它的 state/interrupt 原语不能减少图调度/检查点/重试的自研量：选 B。
- 若两者都只能靠大量自研、且 G3/G6 无法稳定通过：结论为 No-Go，暂缓 A3，先在报告中列出阻塞点。
- 报告必须给出 Go / No-Go、推荐运行时、v1 最小数据模型与需要另起的实施变更。

### 6. 确定性回放沿用现有评测方式

`AgentEvaluationReplayTest` 已证明：脚本化 `AgentRuntime` 可以驱动真实 `AgentRunService`、工具与注册表，产出 `target/agent-eval-report.json`，且硬门禁失败即测试失败。图回放沿用同一思路：

- 节点执行器注入脚本化输出，不调用真实模型。
- 快照保存每个节点的输入摘要、输出摘要、尝试次数与状态。
- 重放时校验节点序列、状态迁移与摘要一致；确认/拒绝用例继续作为硬门禁。

## Risks / Trade-offs

- [AgentScope 的 `AgentStateStore` 是会话级，不是图级] → 原型显式比较“复用/不复用”，不把会话状态误当检查点；报告中写清边界。
- [`InterruptControl` 是进程内中断，不保证跨重启恢复] → G3 用新执行器实例恢复，而不是在同一实例内 resume。
- [现有 `ai_agent_run` 只允许一个待确认动作] → v1 图原型限定单活动节点、单待确认；多待确认/并行分支列为非目标。
- [写节点重试可能重复副作用] → 重试只针对可重试失败，并复用参数摘要与一次性授权；生产实施必须保证节点幂等或把写操作放在确认之后。
- [测试专用状态存储与生产 MySQL 有差异] → 报告区分“已验证的协议/状态机”与“待生产验证的存储实现”，不把文件存储结论冒充 MySQL 结论。
- [原型可能滑向自研框架] → 原型限定 3 节点、单活动节点、无 UI/无并行；LOC 与门禁结果作为是否继续的依据。
- [报告结论依赖本地制品] → 官方文档不可访问时，以 BOM/jar/`dependency:tree` 为证据并在报告中注明；不凭记忆断言 API 存在。

## Migration Plan

1. 在测试作用域实现原型与门禁测试；运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test -Dtest=AgentGraphRuntimeSpikeTest`。
2. 记录 G1–G8 的命令、输出、LOC 与结论，写中英文报告。
3. 更新 `docs/zh|en/spike/README.md` 与 `ROADMAP.md` A3 状态。
4. 删除原型测试与任何临时文件；不保留生产代码改动。
5. 回滚：删除变更目录与报告即可；本 spike 不触碰运行中的系统。

## Open Questions

- 图定义 v1 用 Java DSL 还是数据库 JSON？本 spike 用 Java DSL 验证执行器，不回答管理面问题；由实施变更决定。
- 生产检查点复用 `ai_agent_run` 还是新建图运行表？本 spike 只给建议，不迁移。
- 是否需要并行分支与 join？A3 判据未要求，v1 明确不做；出现真实需求再立项。
