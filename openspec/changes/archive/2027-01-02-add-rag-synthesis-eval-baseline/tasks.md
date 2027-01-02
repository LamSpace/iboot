# Tasks

## 1. 评测语料、基线与确定性评分

- [x] 1.1 新增 `iboot-ai/src/test/resources/rag/synthesis-eval-corpus.json`：24 篇合成文档（含部门、主题、所有者用户/部门、可区分要点）、12 道跨文档综合题（每题 ≥2 个预期来源文档与预期要点）、12 道单事实对照题与 4 个权限隔离用例；新增 `iboot-ai/src/test/resources/rag/rag-eval-baseline.json` 骨架（`corpusVersion`、`minSingleFactRecallAt5: 0.80`、单事实退化阈值与 `pureRagReference` 字段）；新增语料 schema 校验单元测试，断言文档/问题引用完整、综合题来源文档数、预期要点非空与权限用例完整，运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=RagEvaluationCorpusTest` 通过
- [x] 1.2 在 `iboot-ai` 测试范围实现确定性评分工具（文本归一化、预期要点匹配、引用解析与无效引用处理、要点覆盖/引用正确率/引用来源覆盖率/Recall@5/token 与 p95 聚合）及单元测试，覆盖中文标点/空白、同义表述、越界引用、空回答与延迟分位数等边界；运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=RagEvaluationScorerTest` 通过

## 2. 真实模型综合评测与基线固化

- [x] 2.1 实现 `RagSynthesisEvaluationCloudTest`（`@Tag("cloud")`、Testcontainers MySQL/Elasticsearch、独立数据库与索引）：缺少 `DASHSCOPE_CHAT_API_KEY`/`DASHSCOPE_EMBEDDING_API_KEY` 时跳过；入库语料后用真实 Embedding 检索、复用 `RagPromptBuilder` 并调用关闭思考模式的 OpenAI 兼容对话接口，按 `RagChatService` 规则生成/解析引用，运行综合题、单事实题与权限隔离用例，输出 `target/rag-eval-baseline-report.json` 并执行门禁；验证默认测试分组排除 cloud 类（运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test` 确认不发起云端调用）
- [x] 2.2 加载 `.env` 手动运行 `RagSynthesisEvaluationCloudTest`（必要时启用网络代理）：首次运行记录单事实与综合题实测指标，将 `pureRagReference` 与保守退化阈值写入 `rag-eval-baseline.json`，再次运行确认单事实 Recall@5 ≥ 0.80、单事实指标不低于退化阈值、权限泄漏数为 0、报告包含全部指标与逐题结果，并记录 token 用量与 p95 数据

## 3. 文档与收尾验证

- [x] 3.1 更新 `docs/zh/22-AI 工作台操作指南.md` 与 `docs/en/22-ai-workbench-guide.md` 的 RAG 评测章节（语料/基线文件、手动运行命令、报告路径、指标与门禁、默认构建隔离与成本提示），同步 `ROADMAP.md` A6 前置状态与最近更新日期、`docs/zh|en/01` 的 LLM Wiki 下一步标注；运行 `bash scripts/check-docs-i18n.sh --update-hashes` 后再次运行 `bash scripts/check-docs-i18n.sh` 通过
- [x] 3.2 运行 `openspec validate add-rag-synthesis-eval-baseline --strict`、`mvn -s /home/lam/repo/settings.xml -pl iboot-ai test`（默认分组，不调用真实模型）与 `git diff --check`，确认工作区不包含评测报告、临时容器或真实密钥

## Workflow follow-up

- 按项目评审要求完成后归档本变更。
- 归档后核对 `openspec/specs/knowledge-base-rag/spec.md` 的新增需求已同步，且 `ROADMAP.md` 与 `docs/zh|en/22` 的评测说明和链接有效。
- A6 LLM Wiki 知识编译层基于同一评测集与 `pureRagReference` 基线另行立项。
