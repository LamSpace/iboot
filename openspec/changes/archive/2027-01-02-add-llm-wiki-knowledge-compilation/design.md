# Design

## Context

- 现有知识库 RAG（`iboot-ai`）：`KnowledgeIngestionService` 解析、分块、Embedding 并写入 ES 分块索引；`KnowledgeRetrievalService` 使用 `KnowledgeAccessService` 预过滤后执行 BM25 + kNN + 应用层 RRF；`RagChatService` 调用 `RagPromptBuilder` 构造 `[n]` 引用上下文，引用字段为 `index / kbId / docId / docTitle / pageNo / chunkIndex / snippet`。
- 权限模型：`PermissionScope`（RBAC + 五级数据范围）经 `PermissionScopeClient` 在控制器入口获取，权限不可用时返回 503；文档归属记录在 `ai_document.owner_user_id / owner_dept_id`，知识库可见范围记录在 `ai_knowledge_base`。
- 存储：MySQL 保存知识库/文档/分块元数据，Silo 保存原文，ES 分块索引（`iboot-kb-chunk-v1`）保存可检索分块；现有迁移到 `V26`。指标在 `AiMetrics`，每日 token 配额在 `QuotaService`（全局 + 用户）。
- 评测（PR #258）：`synthesis-eval-corpus.json` 的 24 篇文档/12 综合/12 单事实/4 权限用例与 `rag-eval-baseline.json` 已建立；纯 RAG 综合题指标为 `1.0 / 1.0 / 1.0`（要点覆盖/引用正确率/来源覆盖率），单事实门禁为 Recall@5 ≥ 0.80、要点覆盖率 ≥ 0.90、引用正确率 ≥ 0.90。综合题指标已饱和，无法直接证明提升。

## Goals / Non-Goals

**Goals:**

- 在知识库文档就绪后异步编译 Wiki 页面，按文档增量合并主张；页面/版本/来源/链接/编译任务落 MySQL，正文与结构化主张可审阅、可回滚。
- 以“全部来源文档权限交集”控制页面可见性，检索与读取均为查询前过滤、权限不可用 fail-closed。
- 将已发布可见 Wiki 页面作为额外召回源接入现有 RAG 问答，保持原分块检索路径不变并统一引用契约。
- 编译与查询 token 纳入现有配额和指标；建立可量化、含硬综合题的 Wiki 对照评测与固定门禁。

**Non-Goals:**

- 不新建向量库、不写入 Neo4j 图谱、不改变图谱仅服务组织/RBAC 关系查询的边界。
- 不提供公开 Wiki 站点、多模态页面、跨知识库页面/链接或全库重建式编译。
- 不修改既有 `RagRecallEvaluationTest` 的 50 篇召回语料与门禁，不改变默认关闭时既有 RAG 的检索/引用/无命中语义。
- 不引入新的模型或 Embedding 供应商；不在默认构建或 PR CI 发起云端模型调用。

## Decisions

### D1：开关、触发时机与异步执行

- 新增配置 `iboot.ai.wiki.enabled`，默认 `false`。关闭时不创建编译任务、不查询 Wiki 索引、不改变任何既有 RAG 行为。
- 开启后，文档在入库 `READY`、重建索引（reindex/retry 成功）后创建或复用一条文档级编译任务；删除文档时先在事务中标记相关页面 `STALE` 并移除该文档来源，再异步清理/重编译受影响页面。只提供按文档手动重编译接口，不提供全库重建接口。
- 编译采用独立 `ai_wiki_compile_job` 表 + 定时 worker（参考 `KnowledgeIngestionWorker` 的认领/重试模式）：事务内认领、事务外调用模型；状态 `PENDING / RUNNING / COMPLETED / FAILED`，最多 3 次尝试、指数退避，错误码包含非法输出、配额耗尽、模型失败、Embedding 失败、超时；重复执行按 `(docId, 来源版本)` 幂等，不产生重复版本。
- 选择文档级 ASYNC 而非上传同步编译：上传不被模型延迟和失败阻断；文档级增量天然满足“只重编译受影响页面”；全库重建在成本和验收上明确禁止。

### D2：数据模型与存储

新增 `iboot-db-init` 迁移 `V27__ai_wiki.sql`（表所有者为 `iboot-ai`），MySQL 为权威存储，ES 仅为可重建的检索副本：

- `ai_wiki_page`：`id`、`kb_id`、`slug`、`title`、`status`（`DRAFT/PUBLISHED/STALE`）、`latest_revision_no`、`published_revision_no`、`published_by`、`published_at`、`create_time`、`update_time`、`deleted`；唯一键 `(kb_id, slug, deleted)`。
- `ai_wiki_page_revision`：`id`、`page_id`、`revision_no`、`title`、`summary`、`body`（由已校验主张渲染的正文）、`claims_json`（`[{key, text, sources:[{docId, chunkIndex, chunkId, pageNo, headingPath}]}]`）、`links_json`（`[{targetSlug, relation}]`）、`model`、`prompt_version`、`prompt_tokens`、`completion_tokens`、`rollback_from_revision_id`、`created_by`、`create_time`；唯一键 `(page_id, revision_no)`，版本只追加不覆盖。
- `ai_wiki_page_source`：`page_id`、`doc_id`、`chunk_index`（或按页面来源文档索引），用于按文档定位受影响页面与权限交集计算。
- `ai_wiki_link`：`from_page_id`、`target_slug`、`target_page_id`（可空，目标页面出现后回填）、`relation`；唯一键防重复，反链按 `target_page_id` 查询。
- `ai_wiki_compile_job`：`id`、`kb_id`、`doc_id`、`trigger_type`、`status`、`attempts`、`next_attempt_at`、`error_code`、`error_message`、`prompt_tokens`、`completion_tokens`、`create_time`、`update_time`。
- 正文与摘要由结构化主张渲染（按来源文档分组列出主张及来源标注），不直接落库模型自由文本正文；原始文档正文仍在 Silo，不新增对象存储桶/服务。
- 考虑过的替代：把 Wiki 页面直接写入分块索引——会使页面与原文分块权限/生命周期混淆且难以实现“来源权限交集”，故采用独立 ES 索引 + MySQL 权威状态。

### D3：编译协议、校验与增量合并

- 编译输入为单篇文档的元数据与全部分块（chunkIndex、pageNo、headingPath、content，受总字符上限保护）；提示词要求只输出结构化 JSON：`pages:[{slug, title, summary, claims:[{text, sources:[chunkIndex...]}], links:[{targetSlug, relation}]}]`，关闭思考模式并降低温度，记录模型标识与 `prompt_version` 到版本记录。
- 严格校验（不通过即整次任务失败，不落库部分页面）：JSON 结构/slug/长度/页面数/主张数/链接数上限；每条主张文本非空且至少一个来源分块；所有 `chunkIndex` 必须属于当前文档分块集合；页面至少一条有效主张。校验失败返回 `COMPILE_INVALID_OUTPUT`，已有 PUBLISHED 页面不被覆盖（文档变更场景保持 `STALE`，不恢复旧内容）。
- 增量合并（每篇文档一次编译）：按 `kb_id + slug` 定位页面；新版本由“其他来源文档的既有主张（保持原文与出处）”+“当前文档的新主张”组成，仅重新加载/替换当前文档来源的主张并更新 `ai_wiki_page_source`；当前文档不再产出的页面移除其来源主张，无剩余来源的页面标记 `STALE`。其他未被当前文档引用的页面不创建版本、不更新 `updated_at`。链接在校验后按同知识库 slug 解析，未命中链接保留为待解析记录或丢弃为无效，绝不生成跨知识库链接。
- 选择“按文档生成主张片段 + 按 slug 合并”而非“每次拿整库文档调模型”：避免编译 token 随库规模增长，保证新增文档只影响自身来源页面，也自然形成跨文档聚合页面（同一主题/概念页聚合多篇文档的带出处主张）。

### D4：页面状态机、人工审阅与回滚

- 状态转换：
  - 新编译页面：创建 `DRAFT`（不索引、不参与问答）。
  - `PUBLISHED` 页面的来源文档重建/删除：立即转 `STALE` 并从检索可见集合与 Wiki 索引移除；重新编译只生成新版本，需人工发布后回到 `PUBLISHED`。
  - `DRAFT` / `STALE` → `PUBLISHED`：审阅人发布指定（或最新）版本，写入 `published_revision_no` 并同步索引。
  - `PUBLISHED` → `PUBLISHED`（回滚）：以目标历史版本内容创建新版本（`revision_no + 1`，记录 `rollback_from_revision_id`），发布并重建索引；不可变历史保留。
- 审阅 API（`/api/ai/wiki`）：分页/筛选查看页面与编译任务、页面详情（版本、主张来源、出链/反链）、发布、回滚、按文档手动重编译。新增权限 `ai:wiki:query`（查看审阅页/详情）与 `ai:wiki:manage`（发布/回滚/重编译），迁移 `V27` 增加菜单 `9820` 起并授权超级管理员；普通问答用户沿用 `ai:kb:query`，无需额外 Wiki 权限。
- 门户新增 `ai/WikiView`（菜单 `/ai/wiki`）与 API 客户端、中英文语言包：按知识库/状态筛选页面，查看主张来源与链接，执行发布、回滚与重编译；沿用现有权限指令模式，无 `ai:wiki:manage` 时只读。
- 发布/回滚写入操作日志但不记录页面正文/来源全文，避免内容进入审计表。

### D5：权限交集与 fail-closed

- 新增 `WikiAccessService.visiblePublishedPageIds(scope, kbIds)`：先复用 `KnowledgeAccessService.visibleKnowledgeBaseIds` 与 `documentScopeFilter`；`DENY` 或无可见知识库返回空；随后读取当前 `PUBLISHED` 页面的全部来源文档元数据，只有**所有**来源文档均属于可见知识库且满足数据权限过滤（SELF/DEPT/DEPTS/ALL）时页面才可见；零来源、`DRAFT`、`STALE` 一律不可见。
- 查询与页面读取均在搜索前计算允许页面 ID 集合；Wiki ES 查询用 `pageId` terms 过滤（集合为空直接返回空，不发起查询）。不采用先查 Top-K 再按权限剔除。页面读取/详情也按同一可见集合校验，无权限返回 404/403 且不泄露存在性。
- 权限范围服务不可用：沿用控制器在进入检索前获取 scope 的失败路径返回 503；Wiki 权限计算/数据库异常同样失败关闭，不降级为无过滤。发布/回滚仍需 `ai:wiki:manage` 且管理员可见该页面（超级管理员除外）。
- 复合来源页面（例如主题页聚合四个部门文档）因此只对能看到全部四个来源的用户可见；部分可见用户仍可通过普通分块检索获得其有权查看的原文片段，但绝不出现该聚合页。

### D6：ES 索引、查询融合、提示词与引用契约

- 新增独立 Wiki 索引（默认 `iboot-wiki-page-v1`）：字段 `pageId`（keyword）、`kbId`（long）、`title/summary/body`（cjk text）、`embedding`（dense_vector，复用现有 Embedding 模型与维度）、`publishedRevisionNo`、`updatedAt`；初始化器幂等创建，索引器在发布/回滚时整体替换页面文档，转 `STALE`/删除时删除文档。检索时数据库可见页面 ID 过滤与 ES 文档存在性双保险，索引清理滞后也不会返回非发布页面。
- 查询路径：原有 `KnowledgeRetrievalService.search` 的分块 BM25 + kNN + RRF、Top-K、同文档上限、Embedding 降级逻辑保持不变；新增 `WikiPageRetrievalService` 在可见页面集合内对 Wiki 索引执行 BM25 + kNN + RRF（复用同一 `rankConstant`），取 `wikiTopK`（默认 3）页面。查询 Embedding 复用一次请求向量，Embedding 失败时两路均降级 BM25；Wiki 索引查询失败在开启时返回 `retrieval_unavailable` 503 而非静默遗漏。
- 上下文组装：分块结果保持原顺序与数量；Wiki 页面追加进入统一上下文（受总字符预算约束），无命中仅在分块与 Wiki 页面均为空时成立。`RagPromptBuilder` 扩展为可渲染统一上下文项，Wiki 项包含页面标题、摘要/主张与来源标注；仅分块时提示词与既有行为一致。
- 引用契约：`RagCitation` 增量扩展字段：`type`（`chunk`/`wiki`）、`wikiPageId`（可空）、`sources`（来源文档/分块列表 `[{docId, docTitle, chunkIndex, pageNo}]`）；分块引用的既有字段与取值不变，Wiki 引用保留编号顺序、页面标题、片段与全部来源定位。解析模型 `[n]` 时越界/无法解析编号仍为无效引用、不展示为有效来源；Wiki 页面引用的 `sources` 来自已发布版本的主张出处，不来自模型自由生成。
- 兼容：`/api/ai/rag/chat` 与流式事件的 `meta → citations → token* → done` 事件名不变；Wiki 关闭时响应与现状一致。

### D7：配额、指标、配置与可观测

- 新增 `iboot.ai.wiki.*` 配置：`enabled=false`、编译 worker 轮询/超时/最大尝试/最大输入字符/最大页面与主张数、检索 `topK=3 / candidateK=20 / indexName=iboot-wiki-page-v1`、Embedding 复用 `iboot.ai.rag.embedding.*`；`rag.enabled=false` 时 Wiki 同样不启用。
- 配额：编译调用模型前调用 `QuotaService.assertWithinQuota(document.ownerUserId)`，调用后用实际 usage 调用 `recordUsage(document.ownerUserId, prompt, completion)`，并调用现有 `AiMetrics.tokens` 计入全局 token 指标；配额耗尽不调用模型，任务记录 `QUOTA_EXCEEDED`（可重试），由现有 `iboot_ai_quota_rejected_total{scope}` 指标体现。查询侧复用既有 `RagChatService` 配额与 token 记账；查询 Embedding 计入现有 `stage=query`。
- 新指标：`iboot_ai_wiki_compile_jobs_total{outcome}`、`iboot_ai_wiki_compile_duration_seconds{outcome}`（p50/p95）、`iboot_ai_wiki_pages{state}`（gauge）、`iboot_ai_wiki_query_total{outcome}`、`iboot_ai_wiki_claims_broken_total`（应为 0，防御性计数）；编译 token 通过现有 `iboot_ai_tokens_total` 观测。`iboot-ai-metrics-dashboard.json` 增加 Wiki 编译任务/耗时/页面状态/查询面板；`ai-alerts.yml` 增加编译失败率告警（如 15 分钟失败比例 > 20%）与异常页面告警规则，更新文档并在回归中校验配置可加载。
- 日志：编译任务日志只记录 jobId/kbId/docId/errorCode/token 数，不输出文档全文、主张全文或密钥。

### D8：评测设计、基线饱和处理与固定门禁

- **基线与饱和**：既有 `synthesis-eval-corpus.json`（版本 1）纯 RAG 综合题指标已全为 1.0，无法证明提升且引用正确率作为精确率已饱和。本变更将评测语料升为版本 2，新增 `hardSynthesisQuestions`：6 道题，每题跨两个主题、覆盖 4 个部门的 8 篇预期来源文档与 8 条预期要点（每篇一条，主题两两轮换）。单轮分块检索 `topK=5` 最多覆盖 5 篇不同文档，纯 RAG 要点覆盖率与引用来源覆盖率存在 ≤ 5/8 = 0.625 的结构上限，而 Wiki 主题页聚合 4 篇来源文档、2 个页面即可覆盖全部 8 篇，从而有可验证的提升空间。现有 12 道综合题、12 道单事实题、4 个权限用例内容不变。
- **评测先行**：实现 Wiki 前先将语料升版并执行现有 `RagSynthesisEvaluationCloudTest`（补充 hard 题集指标输出）实测纯 RAG 在硬综合题上的 `keyPointCoverage / citationCorrectRate / citationSourceCoverage / invalidCitationCount`，写入 `rag-eval-baseline.json` 的 `pureRagReference.hardSynthesis`，并同步 `corpusVersion=2`；只有在该纯 RAG 参照存在且硬题未饱和（`keyPointCoverage < 0.90`）后才进入 Wiki 实现。
- **Wiki 真实模型评测**：新增 `RagWikiSynthesisEvaluationCloudTest`（`@Tag("cloud")`），使用现有 MySQL/ES Testcontainers、真实 Embedding 与对话/编译模型，编译并发布 24 篇语料页面后运行 12 道原综合题、6 道硬综合题、12 道单事实题与权限用例（含 Wiki 页面权限交集用例）；报告写 `target/rag-eval-wiki-report.json`，包含 metadata（模型、语料版本、prompt 版本、检索与 Wiki 配置）、`thresholds`、`metrics`（原综合/硬综合/单事实、`compileTokenUsage` 与 `queryTokenUsage` 分开、检索/回答/编译 p95、`permissionLeakCount`、`brokenClaimCount`）、逐题结果与纯 RAG 对照。缺任一真实密钥跳过；默认构建排除 `cloud`。
- **固定门禁**（立项即定死，写入 `rag-eval-baseline.json` 的 `wikiGate`）：
  - 硬综合题：`keyPointCoverage >= pureRagReference.hardSynthesis.keyPointCoverage + 0.10` 且 `>= 0.80`；`citationSourceCoverage >= pureRagReference.hardSynthesis.citationSourceCoverage + 0.10` 且 `>= 0.80`；`citationCorrectRate >= 0.80` 且 `>= pureRagReference.hardSynthesis.citationCorrectRate`。
  - 原综合题：`keyPointCoverage >= 0.95` 且 `citationCorrectRate >= 0.95`。
  - 单事实：`recallAt5 >= 0.80`、`keyPointCoverage >= 0.90`、`citationCorrectRate >= 0.90`（与现有基线退化阈值一致，单事实不劣于基线）。
  - 安全与溯源：`permissionLeakCount == 0`、`brokenClaimCount == 0`；每条已发布主张必须有有效来源。
  - 报告记录编译与查询 token 及 p95 对照数据；无额外硬性成本上限，但数据用于 A6 验收对照。
- **引用指标口径**：由于纯 RAG 引用精确率已饱和，综合类“引用提升”以 `citationSourceCoverage`（预期来源文档覆盖）作为提升指标，同时要求 `citationCorrectRate` 精度不退化；`RagEvaluationScorer` 扩展为支持每个引用映射到一组来源文档（分块引用为该文档，Wiki 引用为页面来源文档集合），并增加 `brokenClaimCount` 检查。

### D9：交付、兼容与文档

- 新增接口均挂在现有网关 `/api/ai/**` 路由下，不新增网关规则；`scripts/regress/golden/ai.json` 通过 full-regress 刷新（新增 `/api/ai/wiki/**` 路径与 DTO schema），并更新路径守恒/覆盖走查。
- 文档同步：`docs/zh|en/22` 新增 Wiki 编译/审阅/权限/配置/评测章节并更新 §11.8 评测表；`docs/zh|en/11` 更新 AI 指标与告警；`docs/zh|en/07` 记录 V27 表；`docs/zh|en/01` 与 `ROADMAP.md` 更新 Agent Native 成熟度与 A6 状态；更新双语锁文件与门户语言包。
- 兼容策略：`/api/ai/rag/chat` 与流式事件只做增量字段扩展；默认关闭 Wiki 时零行为变化；迁移 `V27` 只新增表/菜单，不改既有表结构。

## Risks / Trade-offs

- **模型生成看似有出处但语义不实的主张** → 强制结构化来源校验 + 人工发布门禁（DRAFT 不检索）+ 来源片段展示；评测检查断链主张为 0。
- **编译 token 成本与延迟失控** → 文档级增量编译、输入/输出/页面数上限、先检查配额、失败重试上限；不提供全库重建；评测记录编译与查询 token 对照。
- **ES 索引与 MySQL 状态不一致** → MySQL 为权威，查询用数据库可见 PUBLISHED 页面 ID 作为 ES 前置过滤；发布/回滚同步更新索引，删除/陈旧页面清理失败也不会被检索返回。
- **权限交集计算扩大查询侧开销** → 预计算可见页面 ID 并直接作为 ES terms 过滤；页面/来源规模可控，后续可加缓存但本期不做额外缓存复杂度。
- **引用正确率精确率饱和导致提升判据不可达** → 明确以来源覆盖率作为综合引用提升指标、精确率做不退化约束；硬综合题按 Top-5 容量设计确保纯 RAG 有可测提升空间；若未来 `topK` 配置变化需重测基线。
- **默认测试误触云端费用** → 所有真实模型编译/评测均在 `cloud` 分组，默认构建使用假模型/解析器单测；缺 Key 跳过。
- **既有回归契约漂移** → 新接口/引用增量字段会改变 OpenAPI 快照，任务要求刷新 `scripts/regress/golden/ai.json` 并跑默认测试与文档/OpenSpec 检查。

## Migration Plan

1. 评测先行：语料升版（新增 6 道 hard 综合题）、更新语料校验；运行纯 RAG 云端评测写入 `pureRagReference.hardSynthesis` 与 `corpusVersion=2`，确认硬题纯 RAG 基线未饱和且既有门禁通过。
2. 增加 `V27__ai_wiki.sql` 与菜单/权限、配置与领域/仓储；实现编译解析校验、假模型单测与增量编译/状态机集成测试。
3. 实现审阅 API、权限交集、ES Wiki 索引与发布/回滚/重编译；实现门户 `WikiView` 与语言包。
4. 接入查询融合、统一提示词与增量引用字段；确保 Wiki 关闭回归全通过，再接入指标/看板/告警与文档。
5. 新增 Wiki 云端对照评测、评分扩展与门禁；手动运行记录 Wiki 参考值、token/p95 与改进结果；刷新 AI golden 与 regress 校验，完成默认测试、文档、OpenSpec 严格校验与清理。
6. 回滚：默认关闭 `iboot.ai.wiki.enabled` 即可停止编译与 Wiki 召回；删除新增配置/代码并回退迁移（或保留空表）即可恢复纯 RAG 行为，不影响既有文档、分块索引与图谱。

## Open Questions

（无：硬综合题构造、指标口径、固定门禁与首版范围已按上述决策固定；具体纯 RAG 实测值在首次评测运行后写入基线文件，不改变规格与任务拆分。）
