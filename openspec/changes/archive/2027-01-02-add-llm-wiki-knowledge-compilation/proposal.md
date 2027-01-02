# Proposal

## Why

ROADMAP A6 要求在现有 RAG 之上增加 LLM Wiki 知识编译层：摄入期把文档编译为带双向链接、保留来源出处并可人工审阅的实体/概念/主题页，查询时作为额外召回源，同时保持原 BM25 + kNN + RRF 路径、权限过滤与引用契约不变。

PR #258 已建立纯 RAG 跨文档综合评测基线，但综合题实测指标已饱和（要点覆盖率、引用正确率与来源覆盖率均为 1.0），现有 12 道综合题无法证明 Wiki 带来的提升。因此本变更按“评测先行”先扩展更难的跨文档综合题集（单题覆盖 8 篇文档、超出单轮 Top-5 分块召回容量）并固化纯 RAG 对照，再实现 Wiki 编译、审阅、权限与查询融合，用同一评测集验证“综合类提升且单事实不退化”。

## What Changes

- 新增 `llm-wiki` 能力：MySQL 新增 Wiki 页面、版本、来源、链接与编译任务表；文档就绪/重建/删除异步触发按文档增量编译，LLM 结构化输出经严格校验后按知识库 + slug 合并页面主张，有限重试且不阻塞上传；页面支持 `DRAFT / PUBLISHED / STALE`、人工发布与回滚；每条主张必须带可校验的源文档/分块出处；页面可见性取全部来源文档权限交集并在检索前过滤；编译 token 计入现有配额与指标。
- 新增 Wiki 审阅 API 与门户页面（权限 `ai:wiki:query` / `ai:wiki:manage`，菜单 `9820` 起）：查看待审页面、主张来源、双向链接与历史版本，发布、回滚及按文档手动重编译。
- 修改 `knowledge-base-rag` 能力：新增默认关闭的 `iboot.ai.wiki.enabled` 开关；开启后已发布且可见的 Wiki 页面经独立 ES 索引 BM25 + kNN + RRF 作为额外召回源进入问答上下文；原分块检索路径、Top-K、降级与无命中语义保持不变；引用契约以增量字段容纳 Wiki 页面及来源文档/分块清单。
- 评测扩展：`synthesis-eval-corpus.json` 升版并新增 6 道硬跨文档综合题（每题 8 篇预期来源文档）；先回填纯 RAG `hardSynthesis` 对照与固定门禁，再新增 cloud 分组 Wiki 评测类与报告，比较综合/单事实指标、来源覆盖率、token、p95、权限泄漏与断链主张。
- 同步文档、指标看板/告警、OpenSpec 主规格与 AI 接口契约 golden 快照；不新建向量库、不改 Neo4j 图谱、不引入新的模型供应商。

## Capabilities

### New Capabilities

- `llm-wiki`: 知识库文档的异步知识编译、增量页面合并、版本与人工审阅/回滚、主张溯源、页面权限交集与编译配额/可观测。

### Modified Capabilities

- `knowledge-base-rag`: Wiki 页面作为额外召回源、统一引用契约、默认关闭开关与 Wiki 增强评测门禁。

## Impact

- 后端：`iboot-ai` 新增 Wiki 领域/应用/基础设施/接口与编译 worker；`KnowledgeIngestionService`、`RagChatService`、`RagPromptBuilder`、`KnowledgeRetrievalService` 接入编译触发、查询融合与引用扩展；`AiMetrics` 新增指标。
- 数据库与配置：`iboot-db-init` 新增迁移 `V27`（表、菜单与权限）；`RagProperties` 新增 `iboot.ai.wiki.*` 配置（默认关闭）。
- 前端：`iboot-portal` 新增 Wiki 审阅页面、API 客户端与中英文语言包；既有 RAG 引用展示兼容新增字段。
- 测试与交付：`iboot-ai` 新增确定性单测/集成测试与 `cloud` 分组 Wiki 评测；刷新 `scripts/regress/golden/ai.json`；更新 `docs/zh|en/22`、`docs/zh|en/11`、`docs/zh|en/07`、`docs/zh|en/01`、`ROADMAP.md` 与双语锁文件。
- 运行期：新增一次数据库迁移与 `/api/ai/wiki/**` 接口；默认关闭 Wiki 时既有 RAG/上传行为不变，默认构建不调用云端模型。
