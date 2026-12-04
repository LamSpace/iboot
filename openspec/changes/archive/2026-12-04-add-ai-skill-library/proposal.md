# Proposal

## Why

AI 工作台已经具备受控工具调用，但可复用的提示词能力只能写死在每个智能体的 `system_prompt` 里：无法在用户之间共享，也没有审核、下架与来源隔离。A1 技能库把「技能」做成受治理的可复用资产，只扩提示词、不扩工具集，为后续 MCP 接入铺好权限与审计地基。拆分与 OAuth2 前置已完成，本轮可全部在本地开发环境闭环。

## What Changes

- 新增 `ai_skill` 表：内容、可见性（`GLOBAL` / `PRIVATE`）、所有者、状态、审核人/时间、逻辑删除等；内置技能不入库，保留在 classpath。
- 新增全局技能单步状态机：`DRAFT → PENDING → APPROVED / REJECTED → PUBLISHED → SUSPENDED`；私有技能不走审核，仅所有者可用。
- 服务端强制四眼原则：提交者不能审核自己的技能；只有一名具备审核权限的管理员时，全局技能提交默认不可用，规则不降级。
- 新增权限码 `ai:skill:use/create/review/publish/manage`，并接入现有菜单与操作日志；审核通过记录审核人。
- 新增技能 API 与门户「技能库」页面：我的技能、全局技能、待审核队列、发布与下架。
- 智能体运行支持按次选择技能：运行开始时解析并固定技能快照，把技能内容追加到系统提示词；工具白名单、写操作确认与身份传递保持不变，技能不得执行代码。
- 技能标识带来源前缀（`builtin.*` / `global.*` / `user.<ownerId>.*`），不同来源不互相遮蔽。
- 私有技能数量按用户设置上限；技能内容仅接受单文件 `SKILL.md` 纯文本，限制大小。
- 数据迁移、每服务授权矩阵、双语文档与回归测试同步更新。

## Capabilities

### New Capabilities

- `ai-skill`: 技能资产的创建、可见性、审核/发布/下架状态机、四眼原则、权限与运行时提示词装配。

### Modified Capabilities

- `ai-agent`: 运行请求可携带技能选择；技能只增强系统提示词，不得扩大工具白名单、绕过写操作确认或执行代码；运行开始时固定技能快照。

## Impact

- 代码：`iboot-ai`（领域、应用服务、仓储、控制器、运行时提示词装配）、`iboot-portal`（技能库页面、运行页技能选择、API 与 i18n）。
- 数据：新增 Flyway 迁移（`ai_skill`、`ai_agent_run` 记录所选技能、菜单/权限种子）；`scripts/mysql-table-grants.tsv` 增加 `iboot_ai` 写授权。
- 接口：新增 `/api/ai/skills/**`；`/api/ai/agent/chat/stream` 请求增加可选 `skillIds`，向后兼容。
- 文档：`docs/zh` 与 `docs/en` 的 AI 工作台文档、`README.md`、`ROADMAP.md`（实施完成后把 A1 移入已完成）。
- 无新增中间件、无新增服务、无云资源依赖。
