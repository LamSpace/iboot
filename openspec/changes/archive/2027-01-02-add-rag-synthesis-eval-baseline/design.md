# Design

## Context

- 现有 `RagRecallEvaluationTest` 是 `@Tag("cloud")` 的手动评测：使用 Testcontainers MySQL 8.0.45 与 Elasticsearch 9.2.3、真实百炼 `text-embedding-v4`（`DASHSCOPE_EMBEDDING_API_KEY`）对 `rag/eval-corpus.json` 的 50 篇合成文档和 50 道单事实问题计算 Top-5 召回率，写出 `target/rag-recall-report.json` 并断言 Recall@5 ≥ 0.80；默认 Maven 测试排除 `cloud` 分组。
- 知识库 RAG 的检索入口是 `KnowledgeRetrievalService.search(query, kbId, PermissionScope)`：先用 `KnowledgeAccessService` 计算可见知识库与文档权限过滤条件，再执行 BM25 + kNN + RRF；无权限或权限缺失按失败关闭。文档入库通过 `KnowledgeIngestionService.submit(..., ownerUserId, ownerDeptId)` 记录归属用户与部门，支持按 `PermissionScope` 验证五级数据权限。
- 问答提示词由 `RagPromptBuilder` 构造：把 Top-K 分块编号为 `[1]..[N]` 写入 `<context>`，要求只依据资料回答并用编号引用；`RagChatService` 的引用列表包含 `index / kbId / docId / docTitle / pageNo / chunkIndex / snippet`，无命中不调用模型。
- 云端模型调用已有先例：`AgentEvaluationCloudTest` 使用 `DASHSCOPE_CHAT_API_KEY`、`DASHSCOPE_BASE_URL` 与 `IBOOT_AI_CHAT_MODEL`（默认 `qwen3.8-flash`）手动运行；`AgentScopeRuntime` 通过 `enable_thinking=false` 关闭思考模式。`.env` 已提供对话、Embedding、OCR Key。
- `ROADMAP.md` A6 要求“评测先行”：需要跨文档综合问题要点覆盖、引用正确率、单事实不退化、越权隔离和 token/p95 对照数据，现有评测尚未覆盖。

## Goals / Non-Goals

**Goals:**

- 建立固定版本、可重复执行的纯 RAG 跨文档综合评测语料与真实模型评测，产出可对比的基线报告和阈值。
- 同时度量综合类与单事实类质量（要点覆盖、引用正确率/来源覆盖率、单事实 Recall@5）、token 用量、p95 延迟和权限隔离。
- 评分、引用解析与语料校验具备无云端依赖的确定性单元测试，默认构建不产生模型调用或费用。

**Non-Goals:**

- 不实现 A6 LLM Wiki 页面编译、查询召回融合或人工审阅流程。
- 不修改线上 `RagChatService`、`KnowledgeRetrievalService`、`RagPromptBuilder` 的行为与接口。
- 不把云端评测接入默认 CI；不改变现有 `RagRecallEvaluationTest` 的语料与门禁。
- 不评判云端模型本身的排名或成本优化，不引入新的 Embedding/对话供应商。

## Decisions

### D1：独立综合评测语料与基线文件

- 新增 `iboot-ai/src/test/resources/rag/synthesis-eval-corpus.json`，作为 A6 后续对照的“同一评测集”，与既有 `eval-corpus.json` 分离，避免改动已归档的 50 篇召回基线：
  - `version`（语料版本）
  - `documents`（24 篇合成文档）：字段 `id`、`title`、`department`、`ownerUserId`、`ownerDeptId`、`topic`、`content`；覆盖至少 4 个部门/主题，每篇包含可区分的数值/流程要点，供跨文档比较。
  - `synthesisQuestions`（12 道）：每题 `id`、`question`、`expectedDocumentIds`（≥2 篇预期来源文档）与 `expectedFacts`（`label` 与可接受表述 `terms` 列表，至少 1 条）。
  - `singleFactQuestions`（12 道）：每题 `id`、`question`、`expectedDocumentId`（唯一）与 `expectedFacts`。
  - `permissionCases`（4 个）：`id`、`question`、`allowedScope` / `deniedScope`（与 `PermissionScope` 对齐的权限字段）、`allowedDocumentIds`、`protectedDocumentIds`（受限来源文档）。
- 语料全部为合成数据，与真实用户/业务文档无关；修改语料必须递增 `version`，所有问题引用的文档 ID 必须存在于 `documents`。
- 新增 `iboot-ai/src/test/resources/rag/rag-eval-baseline.json`：记录 `corpusVersion`、`minSingleFactRecallAt5`（0.80，与既有召回评测一致）、`minSingleFactKeyPointCoverage` 与 `minSingleFactCitationCorrectRate`（初始基线实测后按保守容差确定）、`pureRagReference`（综合题与单事实题的要点覆盖率、引用正确率/来源覆盖率、token 与 p95 参考值，供 A6 对比）及参考模型/Embedding 标识。
- 既有 `RagRecallEvaluationTest` 与 `eval-corpus.json` 保持不变；新评测的单事实组在同一综合语料上提供单事实对照，整体回归同时受原有 50 篇召回评测和本基线约束。

### D2：真实模型评测执行路径

- 新增 `RagSynthesisEvaluationCloudTest`（`@Tag("cloud")`、`@Testcontainers(disabledWithoutDocker = true)`），沿用既有评测的 MySQL/ES 容器与随机端口模式，使用独立数据库/索引（如 `iboot_ai_synth_eval` / `iboot-kb-synth-eval`），启动测试前清理旧文档与索引。
- 评测开始前 `assumeTrue` 校验 `DASHSCOPE_CHAT_API_KEY` 与 `DASHSCOPE_EMBEDDING_API_KEY` 均非空；缺任一 Key 直接跳过，不发起任何模型调用。
- 入库：按语料 `documents` 调用 `KnowledgeIngestionService.submit(..., ownerUserId, ownerDeptId)` 并 `process` 至 `READY`；Embedding 通过 `RestClient` 调用百炼 OpenAI 兼容 `/v1/embeddings`（`text-embedding-v4`、1024 维），沿用 `RagRecallEvaluationTest` 的 mock `EmbeddingModel` 适配方式；不引入新的生产代码。
- 检索与回答：每个业务问题先调用 `KnowledgeRetrievalService.search`（使用管理员/全量权限 scope），记录检索耗时与 Top-K 分块；若空结果则记录 no-hit、不调用对话模型、回答记空；否则用 `RagPromptBuilder.build(chunks)` 复用线上同一提示词，直接通过 OpenAI 兼容 `/v1/chat/completions` 调用（`DASHSCOPE_BASE_URL`、`IBOOT_AI_CHAT_MODEL` 默认 `qwen3.8-flash`、`temperature=0`、`enable_thinking=false`，响应含 `usage`）以确保测试可控且不依赖完整 Spring 上下文；记录回答耗时、输入/输出/总 token 与回答正文。
- 引用：与 `RagChatService` 一致地按 Top-K 顺序生成 `[1]..[N]` 引用（docId、标题、页码/段落路径、片段）；从回答正文解析 `[n]` 引用编号，编号在有效范围内才映射到引用；超出范围的编号记入 `invalidCitations`，不计为正确来源。
- 权限用例：对每个 `permissionCases` 分别以 `allowedScope` 与 `deniedScope` 调用 `KnowledgeRetrievalService.search`；断言拒绝范围结果不含 `protectedDocumentIds`，允许范围能看到预期可见文档；对拒绝范围若发生命中，进一步确认 `RagPromptBuilder` 生成的提示词不含受限文档 ID/标题/内容。权限用例只做检索与提示词校验，不调用对话模型，控制 token 消耗。

### D3：确定性评分、指标定义与产物

- 新增测试范围的评分工具（可放在 `iboot-ai/src/test/java` 的评测支持包中），全部方法纯函数、无 Spring/网络依赖：
  - 文本归一化：去空白与中英文标点、转小写，保留中文、字母与数字；
  - 要点覆盖：某条 `expectedFacts` 的任一 `terms` 归一化后出现在回答中即命中；单题覆盖率 = 命中数 / 预期要点数；聚合为算术平均；
  - 引用解析与正确率：解析回答中的 `[n]`；`citationCorrectRate = 正确引用数 / 全部被引用次数`（含无效引用），正确引用定义为解析到预期来源文档；`citationSourceCoverage = 至少被引用一次的预期来源文档数 / 预期来源文档数`；
  - `singleFactRecallAt5`：单事实题预期文档出现在 Top-5 检索结果的比例；
  - 延迟/用量聚合：检索耗时与回答耗时分别计算 p95（升序第 ceil(n×0.95) 个），token 累计与平均；空回答/无命中按 0 分计入，不丢弃题目。
- 报告固定写到 `iboot-ai/target/rag-eval-baseline-report.json`（不提交），结构包含：`metadata`（`timestamp`、`corpusVersion`、`chatModel`、`embeddingModel`、`retrieval` 配置、运行模式）、`thresholds`（基线阈值）、`metrics`（synthesis：`keyPointCoverage`、`citationCorrectRate`、`citationSourceCoverage`、`invalidCitationCount`；singleFact：`recallAt5`、`keyPointCoverage`、`citationCorrectRate`、`citationSourceCoverage`；`tokenUsage`、`latencyMs` 检索/回答 p95；`permissionLeakCount`）、`results`（逐题问题、预期、检索文档、回答、引用、引用解析、得分、token、延迟）。
- 门禁：
  - 权限泄漏数必须为 0；
  - 单事实 `recallAt5` 必须 ≥ 0.80；
  - 单事实 `keyPointCoverage` 与 `citationCorrectRate` 必须不低于 `rag-eval-baseline.json` 中的退化阈值；
  - 综合类指标当前作为 `pureRagReference` 记录到基线文件，不在本变更设置提升门槛（由 A6 变更在同一语料/model 上对比提升与单事实不退化）。
- 初始基线流程：首次真实模型运行后，将实测的单事实指标按保守容差（如不低于实测值且留出模型波动空间）写入基线阈值，将综合与单事实实测参考值写入 `pureRagReference`；随后再运行一次确认全部门禁通过。

### D4：默认构建与成本隔离

- 云端评测类只放在 `cloud` 分组，依赖现有 surefire 配置默认排除；评分工具、语料 schema 校验与指标计算单元测试属于默认分组，默认 `mvn -pl iboot-ai test` 不触发任何 DashScope 请求。
- 手动运行命令沿用现有评测约定：`set -a; source .env; set +a` 后执行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=RagSynthesisEvaluationCloudTest -Dsurefire.excludedGroups=disabled`；Testcontainers 需要 Docker，百炼调用需要网络/代理与可用 Key。
- 语料规模控制在 24 篇文档、24 道问答 + 4 个权限用例（权限用例不调用对话模型），手动一次评测约 24 次回答生成调用，成本可控。

### D5：文档与路线图同步

- 更新 `docs/zh/22-AI 工作台操作指南.md` 与 `docs/en/22-ai-workbench-guide.md` 的 RAG 测试/评测章节：说明综合评测语料与基线文件位置、手动运行命令、报告路径、指标定义与门禁（单事实 Recall@5 ≥ 0.80、权限零泄漏）、默认构建不调用云端模型及成本提示；保留原有 50 篇召回评测说明。
- 更新 `ROADMAP.md`：A6 行的时机/前置说明改为“RAG 跨文档综合评测基线已建立（见 docs/zh/22），可据此立项 LLM Wiki 知识编译层”，最近更新日期同步；在 `docs/zh|en/01` 的 Agent Native 下一步中把 LLM Wiki 标注为“评测基线已建立，待立项”（成熟度“知识编译未开始”保持不变）。
- 运行 `bash scripts/check-docs-i18n.sh` 更新 `docs/en/i18n-lock.json` 并复检。

## Risks / Trade-offs

- **LLM 输出波动导致基线不稳** → 固定语料、固定 `RagPromptBuilder` 提示词、`temperature=0`、`enable_thinking=false`；预期要点使用可接受表述列表覆盖同义说法；阈值记录参考模型与保守容差，模型变更时显式更新基线。
- **要点匹配中文表述差异** → 归一化去标点/空白，语料事实使用文档中明确出现的数值/名称，`terms` 覆盖常见同义表述；确定性匹配不依赖额外 LLM 裁判，评分逻辑由单元测试覆盖。
- **评测误入默认 CI 产生费用** → `@Tag("cloud")` 与现有 surefire 排除配置；缺 Key 时 `assumeTrue` 跳过；文档明确手动运行方式与 token 成本。
- **Testcontainers 镜像与资源** → 复用既有 MySQL 8.0.45 / ES 9.2.3 镜像与 `disabledWithoutDocker`，沿用测试模式；语料规模小，容器启动与单次评测可接受。
- **权限基线只覆盖检索阶段** → 本基线验证检索前置过滤与提示词不含受限内容，作为 A6 页面可见性评测的基础；A6 仍需在 Wiki 页面/查询层补充来源权限交集验证。
- **引用解析与线上展示差异** → 评测侧沿用 `RagChatService` 的引用编号/字段与“只把检索结果内编号视为有效来源”的规则；无命中不调用模型，与线上一致。
- **文档双语数字校验失败** → 双语文档中三位以上数字、代码与命令保持一致，完成后运行 i18n 检查器。

## Migration Plan

1. 新增综合评测语料与基线配置骨架，先实现确定性评分/引用解析/语料校验单元测试并在默认构建通过。
2. 实现 `cloud` 分组综合评测类，验证缺 Key/默认构建不触发真实调用；检查容器、索引清理与报告结构。
3. 加载 `.env` 手动运行真实模型评测，记录 `pureRagReference` 与阈值到 `rag-eval-baseline.json`；再次运行确认单事实门禁、权限零泄漏与报告完整性通过。
4. 更新 `docs/zh|en/22`、`ROADMAP.md`、`docs/zh|en/01` 与双语锁文件，运行文档检查、OpenSpec 校验与 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test`（默认分组）回归。
5. 后续由 A6 变更基于同一语料与 `pureRagReference` 定义 Wiki 编译层提升门槛与单事实不退化阈值。

回滚：移除新增测试资源/测试类并恢复 `rag-eval-baseline.json` 与文档即可；无生产数据库、接口或线上行为变更，不影响既有召回评测。

## Open Questions

（无：阈值具体数值在首次基线实测后按 D3 规则写入基线文件，不改变规格与任务拆分。）
