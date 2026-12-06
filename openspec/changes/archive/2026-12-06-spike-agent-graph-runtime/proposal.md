# Proposal

## Why

A3 要给 Agent Native 补上图编排：多步流程可暂停/恢复、状态持久化、失败节点可重试，且现有确定性回放不退化。但运行时选型没有结论：ROADMAP 把 AgentScope Java 2.0.1 Graph 标为“待 spike”；本地 2.0.1 制品（BOM、core、harness、extensions）中没有 graph / pipeline / workflow 模块，core 只提供 `ReActAgent`、`AgentState`/`AgentStateStore`、中断与 plan mode 等原语。直接按“框架自带图编排”立项，可能把不存在的 API 写进设计；直接自研又可能重复造轮子。先用一个与生产代码隔离的 spike 回答“AgentScope 2.0.1 能否承载 A3 的判据，还是需要轻量图执行器”，再决定实施变更。

## What Changes

- 新增一个**临时 spike 原型**（`iboot-ai` 测试作用域，或独立的 `spike/agent-graph/`，以依赖与集成成本更低者为准），实现一条 3 节点图：只读节点 → 写操作待确认节点 → 汇总节点；验证暂停、持久化、恢复、失败节点重试与确定性回放。
- 复核 AgentScope Java 2.0.1 的图编排能力：BOM 与 `dependency:tree` 中是否存在 graph 模块；`ReActAgent`、`AgentStateStore`、`MysqlAgentStateStore`、`InterruptControl`、`PlanModeContextState` 能覆盖到什么程度；官方文档/发布说明若可访问则一并记录，不可访问时以本地制品为证据。
- 对比两个候选运行时：
  1. **AgentScope 2.0.1 + 自研图壳层**：复用 `ReActAgent` 作为节点执行器，外层自研图调度与检查点。
  2. **轻量图执行器**：不复用 AgentScope 的图能力（不存在），以现有 `AgentRuntime`、`AgentTool`、`AgentRepository` 为基础，节点执行与状态机自研。
- 产出中英文 Spike 报告 `docs/{zh,en}/spike/agent-graph-runtime-report.md`，登记 Spike 索引，并更新 ROADMAP A3 状态与下一步建议。
- **不修改**生产代码、数据库迁移、服务配置或根 POM；spike 原型在报告完成后删除，不进入部署清单。
- 若结论是“轻量图执行器”，另起实施变更；若 AgentScope 有可用图能力，则在实施变更中复用，不在本 spike 内落地。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

（无。本变更只做运行时可行性验证与报告，不改变规格行为；`.openspec.yaml` 已设置 `skip_specs: true`。）

## Impact

- 新增：临时 spike 原型（位置由 design 决定）、`docs/zh|en/spike/agent-graph-runtime-report.md`。
- 更新：`docs/zh|en/spike/README.md` 索引、`ROADMAP.md` A3 状态；无生产代码、数据库迁移或服务配置变化。
- 依赖：不新增运行时依赖；AgentScope 2.0.1 已在 `iboot-ai` 中。若 spike 需要 test-scope 依赖，只进入测试作用域，不进入根 POM 或业务模块。
- 回滚：删除 spike 原型与报告即可，不影响运行中的系统。
