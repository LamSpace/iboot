# Tasks

## 1. 评测先行：硬综合题与纯 RAG 对照

- [x] 1.1 将 `iboot-ai/src/test/resources/rag/synthesis-eval-corpus.json` 升为版本 `2`，新增 6 道 `hardSynthesisQuestions`（每道依赖同一知识库 2 个主题共 8 篇预期来源文档与 8 条预期要点，内容覆盖全部 6 个主题两两轮换），保持既有 12 综合/12 单事实/4 权限用例不变；扩展 `RagEvaluationCorpusTest` 校验硬题数量、来源文档数、预期要点与 ID 引用完整性，运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=RagEvaluationCorpusTest` 通过
- [x] 1.2 扩展纯 RAG 评测支持 `hardSynthesisQuestions`（记录 `hardSynthesis` 聚合与逐题结果），运行 `set -a; source .env; set +a; TESTCONTAINERS_RYUK_CONTAINER_IMAGE=testcontainers/ryuk:0.12.0 mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=RagSynthesisEvaluationCloudTest -Dsurefire.excludedGroups=disabled`，将实测 `pureRagReference.hardSynthesis`、`corpusVersion: "2"` 与固定 `wikiGate` 阈值写入 `iboot-ai/src/test/resources/rag/rag-eval-baseline.json`；确认纯 RAG 硬综合题 `keyPointCoverage < 0.90`（未饱和）且原有综合题与单事实门禁通过

## 2. 数据模型、迁移与配置

- [x] 2.1 新增 `iboot-db-init/src/main/resources/db/migration/V27__ai_wiki.sql`：创建 `ai_wiki_page`、`ai_wiki_page_revision`、`ai_wiki_page_source`、`ai_wiki_link`、`ai_wiki_compile_job` 表及索引；插入菜单 `9820`（`/ai/wiki`，`ai/WikiView`）与 `ai:wiki:query`、`ai:wiki:manage` 权限按钮并授权超级管理员；补充迁移/DTO 校验测试，运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-db-init test` 通过
- [x] 2.2 在 `RagProperties` 增加 `iboot.ai.wiki.*` 配置（`enabled=false`、worker 轮询/尝试/超时、编译输入输出限制、`IndexName`、`topK`、`candidateK`、`rankConstant`、Embedding 复用现有配置）；实现 Wiki 页面/版本/来源/链接/编译任务领域模型、状态枚举与 `WikiRepository` 持久化（版本只追加、唯一约束与幂等认领），补充仓储与配置校验单元测试

## 3. 编译流水线、校验与增量合并

- [x] 3.1 实现 Wiki 编译提示词与确定性输出解析/校验组件（结构/slug/长度/页面与主张/链接上限；每条主张必须引用当前文档真实 `chunkIndex`；非法输出整批拒绝；记录 `prompt_version`），编写 `WikiCompileParserTest` 覆盖合法输出、缺失主张、无效分块引用、超限与非法 JSON；运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=WikiCompileParserTest` 通过
- [x] 3.2 实现编译模型适配（复用现有对话模型配置与关闭思考模式/低温度设置，记录模型标识与用量）、配额与指标接线（调用前 `assertWithinQuota(document.ownerUserId)`，调用后 `recordUsage` 与 `AiMetrics.tokens`，配额耗尽不调用模型）及 `WikiCompileWorker`（事务认领、最大 3 次尝试/退避、`COMPILE_INVALID_OUTPUT`/`QUOTA_EXCEEDED`/模型失败错误码、重复执行幂等）；用假模型与假 Embedding 编写单元/集成测试，验证配额拒绝与重试行为
- [x] 3.3 实现 `WikiCompilationService` 增量合并与文档生命周期钩子：文档 `READY`/重建触发编译任务、删除文档标记相关页面 `STALE` 并移除来源；按 `kb_id + slug` 合并“其他来源文档既有主张 + 当前文档新主张”，仅替换当前文档来源主张，无来源页面转 `STALE`；解析同知识库双向链接（出链/反链）；编写确定性集成测试验证新增文档不触碰无关页面、重建只替换该文档主张、删除后页面退出检索且非法/失败编译不覆盖已发布版本

## 4. 权限交集、审阅 API 与门户

- [x] 4.1 实现 `WikiAccessService`：基于 `KnowledgeAccessService` 计算可见知识库与文档数据范围，页面仅当全部来源文档可见且状态为 `PUBLISHED` 时可见；数据库/权限异常失败关闭；编写单元与集成测试覆盖 SELF/DEPT/DEPTS/ALL、多来源部分可见、零来源、DRAFT/STALE 与权限不可用场景
- [x] 4.2 实现 `/api/ai/wiki` 审阅与管理接口（页面列表/详情含主张来源与出链/反链、编译任务列表、发布、回滚、按文档手动重编译），按 `ai:wiki:query` / `ai:wiki:manage` 控制并复用页面可见性校验；发布/回滚追加不可变版本并记录操作审计（不记录正文）；编写控制器与服务测试覆盖权限、状态转换、回滚与审计
- [x] 4.3 在 `iboot-portal` 新增 `ai/WikiView`（知识库/状态筛选、页面详情主张来源与双向链接、发布/回滚、按文档重编译）及 `src/api/wiki.ts`、中英文语言包与菜单组件映射；无 `ai:wiki:manage` 时只读；运行 `cnpm run build` 验证前端构建通过

## 5. Wiki 索引、查询融合与统一引用

- [x] 5.1 实现 Wiki ES 索引初始化与索引器（独立索引默认 `iboot-wiki-page-v1`，映射 `pageId/kbId/title/summary/body/embedding/publishedRevisionNo/updatedAt`；发布/回滚整体替换页面文档，转 `STALE`/删除时清理）；使用 Testcontainers ES 编写索引器测试，验证非发布页面不写入、重建幂等与权限过滤所需字段存在
- [x] 5.2 实现 `WikiPageRetrievalService`：查询前用 `WikiAccessService` 获取可见已发布页面 ID 集合并作为 ES 过滤条件，执行 BM25 + kNN + 应用层 RRF 取 `wikiTopK` 页面；查询 Embedding 复用单次请求向量，Embedding 失败降级 BM25，Wiki 索引不可用返回 503；编写测试覆盖可见性过滤、降级、空页面集合与排序融合
- [x] 5.3 接入 `RagChatService`：保持原 `KnowledgeRetrievalService` 分块路径/排序/Top-K 不变；当 Wiki 开启时组装分块 + Wiki 页面统一上下文与字符预算，`RagPromptBuilder` 支持统一编号与来源标注；`RagCitation` 增量增加 `type`、`wikiPageId`、`sources` 来源清单并保持分块引用字段不变；无命中仅在双路为空时成立；验证 Wiki 关闭时既有 `RagChatServiceTest`、控制器与流式事件行为完全不变，Wiki 开启路径覆盖新引用解析与无效引用过滤

## 6. 指标、告警与文档

- [x] 6.1 在 `AiMetrics` 注册 Wiki 指标（编译任务结果、编译耗时 p50/p95、页面状态 gauge、查询结果、断链主张计数），更新 `docker/scripts/grafana/provisioning/dashboards/custom/iboot-ai-metrics-dashboard.json` 增加编译/页面/查询面板，更新 `docker/scripts/prometheus/alerts/ai-alerts.yml` 增加编译失败率告警；校验 JSON 与 Prometheus 规则加载（`python3 -m json.tool`、`docker run --rm --entrypoint promtool -v "$PWD/docker/scripts/prometheus:/etc/prometheus:ro" prom/prometheus:v3.16.0 check rules /etc/prometheus/alerts/ai-alerts.yml`）
- [x] 6.2 更新 `docs/zh|en/22`（Wiki 编译/审阅/权限/配置/API 与评测命令、报告、门禁，更新 §11.8 评测表）、`docs/zh|en/11`（AI 指标与告警）、`docs/zh|en/07`（V27 表）、`docs/zh|en/01`（Agent Native 成熟度与下一步）、`ROADMAP.md`（A6 状态与日期），运行 `bash scripts/check-docs-i18n.sh --update-hashes` 后再次运行 `bash scripts/check-docs-i18n.sh` 通过

## 7. 云端对照评测、契约基线与收尾验证

- [x] 7.1 扩展测试范围评分器 `RagEvaluationScorer` 支持“引用编号 → 来源文档集合”映射（分块引用单文档、Wiki 引用页面来源文档集合）与 `brokenClaimCount` 校验；扩展 `RagEvaluationScorerTest` 覆盖多来源 Wiki 引用、精度与来源覆盖率、断链主张边界
- [x] 7.2 新增 `RagWikiSynthesisEvaluationCloudTest`（`@Tag("cloud")`、Testcontainers MySQL/ES、`assumeTrue` 检查 `DASHSCOPE_CHAT_API_KEY`/`DASHSCOPE_EMBEDDING_API_KEY`）：编译并发布 24 篇语料页面，运行原 12 综合题、6 硬综合题、12 单事实题与权限用例（含多来源 Wiki 页面权限交集），输出 `target/rag-eval-wiki-report.json`（metadata、thresholds、原综合/硬综合/单事实指标、编译与查询 token 分开统计、检索/回答/编译 p95、权限泄漏与断链主张计数、逐题结果与纯 RAG 对照）并执行 `wikiGate` 门禁；验证默认 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test` 不执行该 cloud 类
- [x] 7.3 加载 `.env` 手动运行 `RagWikiSynthesisEvaluationCloudTest`（必要时启用代理）：确认硬综合题要点覆盖率与来源覆盖率高于纯 RAG 对照 + 0.10 且绝对值 ≥ 0.80、引用正确率不低于 0.80 且不低于纯 RAG、原综合题 ≥ 0.95、单事实门禁通过、权限泄漏与断链主张为 0；把首次通过的指标、编译/查询 token 与 p95 对照写入 `rag-eval-baseline.json` 的 `wikiReference`，再次运行确认门禁通过
- [x] 7.4 刷新 `scripts/regress/golden/ai.json` 与回归快照（运行全栈回归或 `regress.sh --refresh`，确认路径守恒与路由覆盖通过），清理评测报告、构建产物与临时容器；运行 `openspec validate add-llm-wiki-knowledge-compilation --strict`、默认 `iboot-ai` 测试（本机需 `IBOOT_TLS_CERT_DIR=/home/lam/workspace/iboot/docker/certs` 与 `TESTCONTAINERS_RYUK_CONTAINER_IMAGE=testcontainers/ryuk:0.12.0`）、`bash scripts/check-docs-i18n.sh` 与 `git diff --check`，确认工作区不包含报告、临时容器或真实密钥

## Workflow follow-up

- 按项目评审要求完成后归档本变更。
- 归档后核对 `openspec/specs/llm-wiki/spec.md` 为新主规格、`knowledge-base-rag` 增量需求已同步，且 `ROADMAP.md` 与 `docs/zh|en/22` 的链接/门禁数值有效。
- 不得新增全库重建接口；后续 Wiki 页面范围扩展（跨知识库链接、公开站点等）另行立项。
