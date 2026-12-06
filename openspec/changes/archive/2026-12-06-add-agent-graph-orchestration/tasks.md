# Tasks

## 1. 数据与配置

- [x] 1.1 新增 `iboot-db-init/src/main/resources/db/migration/V24__ai_agent_graph.sql`，创建 `ai_agent_graph_run` 表与 `idx_graph_run_user_time`、`idx_graph_run_pending` 索引；验证：本地 Flyway 或 Testcontainers 启动后表与索引存在
- [x] 1.2 在 `scripts/mysql-table-grants.tsv` 增加 `iboot_ai ai_agent_graph_run INSERT,UPDATE,DELETE`；验证：授权清单包含该行，重建账号后写入成功
- [x] 1.3 在 `AiProperties.Agent` 增加 `Graph` 配置（enabled、maxAttempts、approvalTtlSeconds、maxNodes、maxOutputChars、executionTimeoutSeconds），使用 `iboot.ai.agent.graph.*`（避免与 Neo4j 知识图谱的 `iboot.ai.graph` 冲突）；在 `application.yml` 写入默认值、`application-test.yml` 打开测试开关；验证：配置绑定测试通过
- [x] 1.4 更新 `docs/zh/07-数据库设计.md` 与 `docs/en/07-database-design.md` 的 `ai_agent_graph_run` 表说明；更新 `docs/zh/10-后端配置详解.md` 与 `docs/en/10-backend-configuration.md` 的图配置；验证：`python3 scripts/check_docs_i18n.py` 通过

## 2. 图定义与注册表

- [x] 2.1 在 `domain/agentgraph` 新增图定义、节点、节点类型、运行状态、节点状态与运行记录模型；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test-compile` 通过
- [x] 2.2 实现 `AgentGraphRegistry`：收集图 Bean，校验名称唯一、入口存在、边只指向已登记节点、每节点至多一条出边、无环、节点数不超过上限；验证：注册表单元测试覆盖合法与六类非法定义
- [x] 2.3 在测试作用域注册一个 3 节点示例图（只读工具 → 写工具 → Agent 节点或工具节点），供服务/控制器/回放测试复用；验证：注册表能列出该图并返回节点数
- [x] 2.4 在 `docs/zh/22-AI 工作台操作指南.md` 与 `docs/en/22-ai-workbench-guide.md` 增加“代码定义图”示例与 v1 边界；验证：示例与 DSL 字段一致，i18n 检查通过

## 3. 图运行仓储

- [x] 3.1 实现 `AgentGraphRunRepository`：插入运行、按 ID 与用户加载、条件认领待确认、更新节点/输出、结束运行、过期与 `EXECUTING` 超时判定；验证：仓储测试覆盖状态迁移与影响行数
- [x] 3.2 用现有 Testcontainers MySQL 或本地测试库验证 `nodes_json` / `outputs_json` 序列化、用户隔离查询与 `claimForApproval` 并发只成功一次；验证：仓储集成测试通过
- [x] 3.3 在 `docs/zh/07-数据库设计.md` 与 `docs/en/07-database-design.md` 补充列含义、索引与状态迁移；验证：文档与迁移一致，i18n 检查通过

## 4. 图执行器与节点

- [x] 4.1 实现 `AgentGraphExecutor`：从入口顺序执行、每节点后写检查点、输出裁剪、完成/失败状态与从检查点恢复；验证：执行器单元测试覆盖顺序执行与恢复
- [x] 4.2 实现工具节点处理器：只读工具直接执行；写工具返回待确认；未登记工具与权限不足失败关闭；验证：节点测试覆盖只读、写待确认、无权限与未知工具
- [x] 4.3 给 `AgentRunService` 增加接受已解析 `AgentDefinition` 快照的重载，保持现有公共方法行为不变；验证：现有 `AgentRunServiceTest` 全绿，新增重载测试通过
- [x] 4.4 实现 Agent 节点处理器：校验工具白名单全部只读、调用重载执行、收集最终文本、保存子运行 ID；出现 `PENDING_APPROVAL` 时失败关闭；验证：Agent 节点测试覆盖只读、写工具拒绝、配额不足与子运行记录
- [x] 4.5 实现节点重试：按 `retryable` 与上限重试，已完成节点不重复，写工具默认不可重试，重试不绕过确认；验证：重试测试覆盖成功、不可重试、上限耗尽与未确认不执行
- [x] 4.6 在 `docs/zh/22-AI 工作台操作指南.md` 与 `docs/en/22-ai-workbench-guide.md` 增加执行、重试与 Agent 节点只读限制说明；验证：文档与行为一致，i18n 检查通过

## 5. 图运行服务与 API

- [x] 5.1 实现 `AgentGraphRunService`：启动、查询、批准/拒绝、过期、归属校验、认领与异步提交；验证：服务测试覆盖启动、暂停、批准、拒绝、过期、他人运行与重复确认
- [x] 5.2 配置虚拟线程 `TaskExecutor`，启动/批准任务异步执行；测试注入同步执行器保证确定性；验证：异步提交测试与同步执行器测试通过
- [x] 5.3 新增 `AgentGraphController` 与请求/响应 DTO：列出图、启动运行、查询运行、确认/拒绝；使用 `ai:agent:use`；验证：MVC 测试覆盖 200/202、401、403、404、409、410 与参数校验
- [x] 5.4 在 `docs/zh/22-AI 工作台操作指南.md` 与 `docs/en/22-ai-workbench-guide.md` 增加 API 路径、权限、状态码与轮询示例；验证：示例请求与控制器一致，i18n 检查通过

## 6. 审计、指标与回放

- [x] 6.1 实现运行视图：节点状态、尝试次数、输出摘要、子运行 ID、最终输出；不返回待确认原始参数；工具输出经 `ToolResultTrimmer`；验证：视图测试覆盖敏感字段与用户隔离
- [x] 6.2 在 `AiMetrics` 增加图运行、节点耗时、重试、确认与失败指标；在 `iboot-ai-metrics-dashboard.json` 增加图运行、节点耗时、重试/确认面板；验证：指标单元测试通过，Grafana JSON 可解析
- [x] 6.3 实现测试专用 `AgentGraphReplayHarness`：脚本化节点输出、不调用真实模型/下游、确认/拒绝硬门禁、产出 `target/agent-graph-eval-report.json`；验证：回放测试通过，既有 `AgentEvaluationReplayTest` 不退化
- [x] 6.4 在 `docs/zh/11-可观测性设计.md` 与 `docs/en/11-observability.md` 增加图运行指标与面板说明；验证：指标名与代码一致，i18n 检查通过

## 7. 集成、文档与路线图

- [x] 7.1 增加端到端集成测试：只读工具 → 写工具待确认 → 确认/拒绝/过期；Agent 节点只读；用户隔离；新服务实例从检查点恢复；验证：集成测试通过
- [x] 7.2 运行全量 `IBOOT_TLS_CERT_DIR="$PWD/docker/certs" mvn -s /home/lam/repo/settings.xml -pl iboot-ai -am test`；验证：0 failures / 0 errors
- [x] 7.3 更新 `ROADMAP.md` A3 状态为已完成，并把图编排从“未开始”移入已完成说明；验证：A3 行与 Agent Native 成熟度一致
- [x] 7.4 运行 `python3 scripts/check_docs_i18n.py` 与 `openspec validate add-agent-graph-orchestration --strict`；验证：两者均通过
- [x] 7.5 检查 `git status`，确认没有调试代码、临时文件或未授权的生产配置改动；验证：变更范围只含本变更文件

## Workflow follow-up

- 归档本变更前，复核 A3 判据与报告；归档后 `openspec list` 无进行中变更。
- A4 跨服务 Agent 化在 A3 实施完成后另起变更；不在本变更内暴露工具端点或修改网关路由。
- A6 知识编译的前置条件更新为“A3 已完成”，但仍需 RAG 评测基线可量化后再立项。
