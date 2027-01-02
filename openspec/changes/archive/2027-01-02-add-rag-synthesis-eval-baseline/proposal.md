# Proposal

## Why

A6（LLM Wiki 知识编译层）要求“评测先行”：没有可量化的跨文档综合基线不立项。当前 `RagRecallEvaluationTest` 只覆盖 50 篇合成语料的单事实 Top-5 召回率，缺少跨文档综合问题的要点覆盖率、引用正确率、token/p95 延迟以及权限隔离基线，无法判断后续 Wiki 编译层是否真正提升综合类问答且不让单事实问答退化。本次先建立可重复、可对比的纯 RAG 跨文档综合评测基线，为 A6 立项与验收提供数据依据。

## What Changes

- 新增版本化的 RAG 综合评测语料（`iboot-ai/src/test/resources/rag/synthesis-eval-corpus.json`）：合成多部门/多主题文档、需要至少两篇来源文档的跨文档综合问题、单事实对照问题及权限隔离用例，每题声明预期来源文档与预期要点。
- 新增真实模型综合评测（`RagSynthesisEvaluationCloudTest`，`cloud` 分组手动运行）：用现有 Testcontainers MySQL/ES 与真实百炼 Embedding/对话模型执行完整 RAG 检索 + 回答链路，应用与线上一致的权限过滤与引用映射，输出逐题结果与聚合指标到 `target/rag-eval-baseline-report.json`。
- 新增可在默认构建运行的确定性评分与语料 schema 单元测试（不调用云端模型），并维护 `iboot-ai/src/test/resources/rag/rag-eval-baseline.json` 基线阈值与纯 RAG 参考指标。
- 指标覆盖要点覆盖率、引用正确率、引用来源覆盖率、单事实 Recall@5、单事实问答质量、token 用量、检索/回答 p95 延迟与权限泄漏计数；单事实 Recall@5 保持不低于 80%，单事实其余指标不低于是基线退化阈值，权限泄漏必须为 0。
- 更新 `docs/zh|en/22-AI 工作台操作指南` 的 RAG 评测章节与 `ROADMAP.md` 的 A6 前置状态；不实现 LLM Wiki 编译层、不改变 RAG 线上检索/问答行为。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `knowledge-base-rag`: 在既有“召回质量评测”之上增加跨文档综合评测语料、指标与基线报告、单事实退化阈值及评测权限隔离要求。

## Impact

- 测试与测试资源：新增 `iboot-ai` 下评测语料、基线配置、评分工具/单测与 `cloud` 标记评测类；既有 `RagRecallEvaluationTest` 与线上 Java 业务代码保持不变。
- 依赖与环境：手动云端评测需要 `DASHSCOPE_CHAT_API_KEY`、`DASHSCOPE_EMBEDDING_API_KEY`（已有 `.env` 字段）、Docker（Testcontainers）及访问百炼端点；默认构建不触发真实模型调用。
- 文档：`docs/zh|en/22`、`ROADMAP.md`（A6 前置状态）、`docs/en/i18n-lock.json`。
- 产物：手动评测生成 `iboot-ai/target/rag-eval-baseline-report.json`（不提交）；基线指标与阈值提交在 `iboot-ai/src/test/resources/rag/rag-eval-baseline.json`。
