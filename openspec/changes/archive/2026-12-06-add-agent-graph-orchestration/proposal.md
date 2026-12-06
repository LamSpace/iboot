# Proposal

## Why

A3 的运行时 spike 已给出 Go（有条件）结论：AgentScope Java 2.0.1 没有 graph / pipeline / workflow API，A3 应采用轻量图执行器；现有 `AgentRunService` 只支持单次 ReAct 运行，`confirm` 是终态路径，无法承载多节点图的暂停与恢复。当前 AI 工作台能完成单轮工具编排，但还不能把“只读取数 → 写操作确认 → 汇总”这类多步流程作为一个可恢复、可重试、可回放的运行来治理。

本变更把 spike 原型落成生产实现：在 `iboot-ai` 内新增轻量图执行器、Java DSL 图定义与独立图运行检查点，复用既有 `AgentTool`、`AgentToolRegistry`、`AgentContext`、`ApprovalGrant` 与 `AgentRuntime` / `AgentRunService`，不引入 Spring AI Alibaba 或新的运行时依赖。

## What Changes

- 新增 **Java DSL 图定义与注册表**：图名称、入口、节点列表与有向边；v1 只支持单活动节点的顺序 DAG。图定义由代码注册，不提供数据库管理面或门户页面。
- 新增 **`ai_agent_graph_run` 表**（Flyway 迁移）保存图运行检查点：图名称、发起用户、状态、当前节点、节点状态与输出摘要、待确认工具/参数摘要/过期时间、尝试次数与时间戳；记录按用户隔离。
- 新增 **图执行器**：顺序执行节点；工具节点调用 `AgentTool`，Agent 节点调用现有 `AgentRuntime` / `AgentRunService`；写工具节点停在待确认，确认后继续；节点失败按上限重试，已完成节点不重复执行。
- 新增 **图感知确认/恢复**：确认、拒绝与过期复用既有一次性授权语义（运行归属、参数摘要、TTL、单次 claim）；不改变现有 `AgentRunService.confirm` 对普通智能体运行的终态行为。
- 新增 **图运行 API**：启动、查询、确认/拒绝；使用 `ai:agent:use` 权限，按用户隔离，不新增门户页面。
- 新增 **审计、指标与确定性回放**：图运行保存节点状态、输出摘要与 Agent 子运行标识；新增图运行/节点/重试/确认指标；回放使用脚本化节点输出，不调用真实模型，既有 `AgentEvaluationReplayTest` 硬门禁保持通过。
- 新增配置 `iboot.ai.agent.graph.enabled`（默认关闭；避免与 Neo4j 知识图谱的 `iboot.ai.graph` 冲突）、最大尝试次数、确认有效期与最大节点数；不新增中间件或外部依赖。
- 更新数据库迁移、表授权、双语文档与 ROADMAP A3 状态。

## Capabilities

### New Capabilities

- `ai-agent-graph`: 图定义注册、顺序图执行、工具/Agent 节点、检查点与跨请求恢复、写操作确认、失败重试、用户隔离、审计与确定性回放。

### Modified Capabilities

（无。普通智能体运行的行为不变；图节点复用 `ai-agent` 已有的身份、工具、确认、配额、审计与回放要求，新增行为由 `ai-agent-graph` 承载。）

## Impact

- 代码：`iboot-ai`（图领域模型、DSL/注册表、执行器、检查点仓储、应用服务、控制器、指标、测试）；`iboot-db-init`（`V24` 迁移）；`scripts/mysql-table-grants.tsv`。
- 数据：新增 `ai_agent_graph_run`；Agent 节点产生的子运行仍写入既有 `ai_agent_run`，图运行保存子运行标识。
- 接口：新增 `/api/ai/agent/graphs/**`；不修改普通智能体接口的既有语义。
- 权限：图运行使用 `ai:agent:use`；工具节点继续校验各工具的权限码；不新增权限码或菜单。
- 前端：v1 不做门户页面；图定义由代码注册，运行通过 API 或测试驱动。
- 文档：`docs/zh|en` 的 AI 工作台、数据库、配置与架构文档，`ROADMAP.md` A3。
- 依赖：不新增运行时依赖；不引入 Spring AI Alibaba；不使用新的向量库或 MCP 通道。
- 范围边界：不做并行分支、join、循环、子图、图管理 UI、A4 跨服务 Agent 化；Agent 节点在 v1 只允许只读工具，避免嵌套写操作确认。
