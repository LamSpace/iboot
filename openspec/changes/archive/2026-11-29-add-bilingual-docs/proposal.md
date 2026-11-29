# Proposal

## Why

项目托管在 GitHub、面向国际用户，但除根 README 外全部文档只有中文版，英文 README 只能链接中文文档。

## What Changes

- 为 41 个中文文档新增英文版（docs/ 正文、文档索引、spike 报告、docker 与 scripts 的 README）。
- 新增 docs/en/i18n-lock.json 与 scripts/check-docs-i18n.sh，机器校验清单、哈希、结构、技术令牌与链接。
- 新增 .github/workflows/docs-i18n.yml，并设为 master 必过检查。
- 调整根 README、docs/README 的语言导航；补齐 spike 索引漏项。
- 不改变任何代码、构建、部署与运行时行为。

## Capabilities

### New Capabilities

无。本次是文档与 CI 工具，不引入产品能力。

### Modified Capabilities

无。

> 本变更在 .openspec.yaml 中设置 skip_specs: true。

## Impact

- docs/、docker/README.md、scripts/README.md、根 README。
- .github/workflows/、scripts/。
- 不涉及 Java 代码、Maven、Docker 配置、数据库或前端。
