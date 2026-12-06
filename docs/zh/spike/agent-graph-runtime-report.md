# Agent Graph 运行时 Spike 报告

> 语言：[中文](./agent-graph-runtime-report.md) · [English](../../en/spike/agent-graph-runtime-report.md)

> 本报告是 `spike-agent-graph-runtime` 变更的交付物。结论只回答 A3 的运行时选型与可行性，
> 不代表图编排已进入生产代码；原型已在验证后删除。

## 1. 结论

**Go（有条件）**：AgentScope Java 2.0.1 没有 graph / pipeline / workflow API；A3 应采用轻量图执行器。
Spike 原型通过 3 节点图的暂停、持久化、跨实例恢复、确认/拒绝/过期、失败重试与确定性回放。
条件是：

- 现有 `AgentRunService.confirm` 是终态路径，执行待确认工具后直接结束运行，不会恢复图；
  实施变更需要图感知的确认/恢复接缝。
- 图检查点必须落生产存储（MySQL），并处理并发 claim/lease；Spike 只用 JSON 文件验证序列化与跨实例恢复。
- 重试只适用于可重试、幂等的节点；写操作副作用需要幂等键或 outbox。
- v1 只做单活动节点的顺序 DAG；不做并行分支、join、循环、子图。

## 2. 环境与版本

| 组件 | 版本 / 说明 |
|---|---|
| Spring Boot | 4.0.3 |
| JDK | 25 |
| AgentScope Java | 2.0.1 |
| iboot-ai | 当前 master 工作区 |
| 快照存储 | JSON 文件（测试专用） |
| 测试框架 | JUnit 5 + Mockito + AssertJ |

## 3. 验证架构

```text
[read-users] --ok--> [write-backup: pending approval] --approved--> [summary]
                          |--rejected--> REJECTED
                          |--transient fail--> retry (max 3) --> FAILED
```

## 4. 门禁结果

| 门禁 | 结果 | 证据 |
|---|---|---|
| G1 图 API 复核 | 通过 | BOM、jar 与依赖树均无 graph/pipeline/workflow |
| G2 三节点顺序执行 | 通过 | `AgentGraphRuntimeSpikeTest` 10 个测试全绿 |
| G3 暂停与跨实例恢复 | 通过 | 新执行器只执行 `summary`，只读节点未重跑 |
| G4 确认/拒绝/过期 | 通过 | 确认执行一次；拒绝/过期写调用为 0 |
| G5 失败节点重试 | 通过 | 失败一次后第二次成功；持续失败 3 次后 FAILED |
| G6 确定性回放 | 通过 | 两次回放输出一致；生成 `target/agent-graph-spike-report.json` |
| G7 现有链路集成 | 通过（有条件） | 权限与审计快照生效；现有 confirm 不恢复图 |
| G8 复杂度对比 | 通过 | 轻量执行器 302 行；无新增依赖 |

全量 `iboot-ai` 测试 329 个通过；测试进程需要把 `IBOOT_TLS_CERT_DIR` 指向仓库的 `docker/certs`，
否则相对证书路径会按模块目录解析失败。

## 5. AgentScope 2.0.1 能力复核

| 证据 | 结论 |
|---|---|
| BOM 模块清单 | core、harness、extensions；无 graph/pipeline/workflow |
| core 包清单 | agent、state、interruption、tool 等；无 graph 包 |
| `ReActAgent` | 单智能体 ReAct 循环；提供 `streamEvents`、`interrupt`、`saveAgentState` |
| `AgentStateStore` / `MysqlAgentStateStore` | 会话级 `AgentState` 存取；不是图级检查点 |
| `InterruptControl` | 进程内中断；不保证跨重启恢复 |
| `PlanModeContextState` | plan mode 标记；不是图调度 |

本次执行时官方文档站点不可访问，以上结论以本地 `agentscope-bom-2.0.1.pom`、
`agentscope-core-2.0.1.jar`、`agentscope-harness-2.0.1.jar`、
`agentscope-extensions-mysql-2.0.1.jar` 与 `dependency:tree` 为证据。

## 6. 原型与复杂度

原型位于 `iboot-ai` 测试作用域，共 11 个文件、1344 行（含 Javadoc 与 10 个测试）；
其中图执行器 302 行，核心模型约 580 行，测试约 460 行。没有新增运行时依赖。

| 候选 | 自研量 | 复用 | 结论 |
|---|---|---|---|
| A. AgentScope 2.0.1 + 自研图壳层 | 图调度、检查点、重试仍自研 | ReActAgent、state store、interrupt | 只在节点需要 ReAct 循环时作为节点执行器 |
| B. 轻量图执行器 | 302 行执行器 + 模型 | AgentTool、AgentToolRegistry、ApprovalGrant、AgentContext | **推荐** |
| C. 单 ReActAgent + plan mode | 无法表达节点级暂停/恢复/重试 | ReActAgent | 排除 |

## 7. 关键发现：确认路径不可恢复

`AgentRunService.confirm` 执行待确认工具后直接 `markFinished`，运行结束；它不知道图快照，
也不会把控制权交回图执行器。Spike 测试 `existingConfirmExecutesOnceButDoesNotResumeGraph` 证明：
现有确认执行一次后，图快照仍为 `PENDING_APPROVAL`；图执行器需要自己的 `approve` 路径
（复用 `ApprovalGrant`）才能继续。实施变更需要在两条路径中选择：

- 图感知 confirm：确认成功后调用图恢复；
- 或图执行器持有确认门，复用 `AgentTool` 的授权校验与审计。

图快照已经记录节点状态、尝试次数与输出摘要，可作为审计与回放的数据源；生产实现需要把它写入
`ai_agent_run.steps_json` 或独立的图运行表。

| 方案 | 优点 | 代价 | 建议 |
|---|---|---|---|
| A. 复用 `ai_agent_run.steps_json` | 无迁移 | 审计轨迹与图状态混用 | 仅原型验证 |
| B. 测试专用存储 | 隔离、可删除 | 非生产实现 | Spike 采用 |
| C. 独立 `ai_agent_graph_run` / `ai_agent_graph_node` 表 | 语义清晰、可查询 | 新增迁移与维护 | 推荐 v1 评估 |

## 8. 失败模式与风险

| 风险 | 影响 | 处置 |
|---|---|---|
| confirm 终态 | 图停在待确认 | 实施图感知恢复接缝 |
| JSON 文件非事务 | 并发或崩溃丢状态 | 生产用 MySQL 与 claim/lease |
| 重试重复副作用 | 写操作重复 | 幂等键或 outbox；只重试安全节点 |
| 单活动节点 | 不支持并行 | v1 明确非目标 |
| 崩溃在 claim 与 execute 之间 | 节点停在 EXECUTING | lease、超时重试与幂等 |

## 9. 结论与后续

- Go（有条件）：A3 采用轻量图执行器，AgentScope 仅作为可选的节点执行器。
- 另起实施变更：图定义、检查点表/列、图感知 confirm、审计与指标、重试分类、v1 顺序 DAG。
- 不引入 Spring AI Alibaba，不新增运行时依赖；确定性回放沿用现有评测方式。
- A4 跨服务 Agent 化在 A3 实施完成后再评估。

## 10. 复现步骤

```bash
mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test -Dtest=AgentGraphRuntimeSpikeTest -Dsurefire.failIfNoSpecifiedTests=false
mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test -Dtest=AgentEvaluationReplayTest,AgentRunServiceTest -Dsurefire.failIfNoSpecifiedTests=false
IBOOT_TLS_CERT_DIR="$PWD/docker/certs" mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test
```

Spike 代码在报告完成后删除；复现时按本报告与上述命令重建原型。
