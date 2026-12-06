# Tasks

## 1. 运行时能力复核（G1）

- [x] 1.1 复核 AgentScope Java 2.0.1 的模块与图 API：检查 `agentscope-bom-2.0.1.pom`、`agentscope-core-2.0.1.jar` 包清单与 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai dependency:tree -Dincludes=io.agentscope`；验证：报告记录“有/无 graph、pipeline、workflow 模块或包”，并给出命令输出
- [x] 1.2 复核现有原语：用 `javap` 检查 `ReActAgent`、`AgentStateStore`、`MysqlAgentStateStore`、`InterruptControl`、`PlanModeContextState` 的公开方法与语义；验证：报告逐项写明“能覆盖什么、不能覆盖什么”
- [x] 1.3 若官方文档可访问，记录 2.0.1 发布说明中的编排/状态/中断能力；若不可访问，在报告中注明“以本地制品为证据”；验证：报告有对应引用或限制说明

## 2. 图原型与顺序执行（G2）

- [x] 2.1 在 `iboot-ai` 测试作用域定义最小图模型（图定义、节点处理器、运行快照），不修改生产代码；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test-compile` 通过
- [x] 2.2 实现 3 节点原型：只读节点 → 写操作待确认节点 → 汇总节点，节点使用测试桩工具与真实 `AgentRunService` / `AgentToolRegistry`；验证：G2 测试通过，节点按边执行且顺序正确
- [x] 2.3 只读节点直接执行、不产生待确认；写节点不直接执行；验证：测试断言只读节点无 `pending_approval`，写节点停在 `PENDING_APPROVAL`

## 3. 暂停、持久化与恢复（G3/G4）

- [x] 3.1 写节点暂停时生成图运行快照（当前节点、节点状态、参数摘要、已完成节点输出摘要）并持久化到测试专用存储；验证：快照可序列化/反序列化，字段完整
- [x] 3.2 用新的执行器实例从快照恢复，已完成节点不重复执行；验证：G3 测试通过，节点执行次数与快照一致
- [x] 3.3 覆盖确认、拒绝与过期三条路径：确认执行一次写节点并继续到汇总；拒绝不执行写节点；过期不执行且状态可辨识；验证：G4 测试通过
- [x] 3.4 记录测试专用存储与生产 MySQL 的差异，给出检查点存储的 A/B/C 建议；验证：报告中有存储取舍表

## 4. 失败节点重试（G5）

- [x] 4.1 在写节点注入一次可重试失败，验证按上限重试并在成功前不推进后续节点；验证：G5 测试通过，尝试次数符合配置
- [x] 4.2 注入不可重试失败，验证运行以可辨识原因结束且不重复执行已完成节点；验证：测试断言状态与执行次数
- [x] 4.3 验证重试不会绕过写操作确认：未确认的写节点不因重试而执行；验证：测试断言写操作调用次数为 0

## 5. 确定性回放（G6）

- [x] 5.1 用脚本化节点输出重放同一用例，不调用真实模型；验证：两次重放的节点序列、状态迁移与输出摘要一致
- [x] 5.2 把图回放接入现有评测报告形态（`target/` 下 JSON 报告），并保留确认/拒绝硬门禁；验证：报告生成且硬门禁用例全部通过
- [x] 5.3 对比“带图/不带图”的回放结果，确认现有 `AgentEvaluationReplayTest` 不退化；验证：现有回放测试通过

## 6. 现有链路集成与选型比较（G7/G8）

- [x] 6.1 验证身份、权限、数据范围与审计不被图执行器绕过：节点执行使用 `AgentContext`，工具调用走 `AgentTool`/现有授权；验证：G7 测试通过，审计步骤可查
- [x] 6.2 对比候选 A（AgentScope 2.0.1 + 自研图壳层）、候选 B（轻量图执行器）、候选 C（单 ReActAgent + plan mode，仅记录排除理由）：记录 LOC、需要自研的调度/状态/重试代码量、依赖与集成点；验证：报告中有 G8 对比表
- [x] 6.3 按 design 的决策规则给出 Go / No-Go、推荐运行时与 v1 最小数据模型；验证：报告结论与门禁证据一致

## 7. 报告、索引与路线图

- [x] 7.1 编写 `docs/zh/spike/agent-graph-runtime-report.md` 与 `docs/en/spike/agent-graph-runtime-report.md`，记录版本、命令、G1–G8 结果、失败堆栈与结论；验证：中英文结构对应
- [x] 7.2 更新 `docs/zh/spike/README.md`、`docs/en/spike/README.md` 索引；验证：报告已登记，原型代码去向写明“临时测试，已删除”
- [x] 7.3 更新 `ROADMAP.md` A3 状态与下一步建议；验证：A3 行反映 Go/No-Go 与后续变更
- [x] 7.4 运行 `python3 scripts/check_docs_i18n.py`；验证：退出码 0

## 8. 清理与校验

- [x] 8.1 删除 spike 原型、测试专用存储与临时文件，确认没有生产代码、迁移或配置改动；验证：`git status` 只包含文档、报告与 ROADMAP
- [x] 8.2 运行 `openspec validate spike-agent-graph-runtime --strict`；验证：通过
- [x] 8.3 复跑相关后端测试，确认既有智能体运行、确认与回放测试不受影响；验证：`IBOOT_TLS_CERT_DIR=<repo>/docker/certs mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test` 通过（329 个测试）

## Workflow follow-up

- 若结论为 Go：另起实施变更，落地图定义、检查点与运行集成；本 spike 不修改生产代码。
- 若结论为 No-Go：在 ROADMAP A3 记录阻塞点，暂缓实施。
- 归档本变更；验证归档后 `openspec list` 无进行中变更。
