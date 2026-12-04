# Design

## Context

AI 工作台当前用一个 `ai_agent` 表存智能体定义，运行时由 `AgentScopeRuntime` 构建 `ReActAgent`，系统提示词直接取自 `system_prompt`；工具由 `AgentToolRegistry` 收口，写操作停在待确认状态。数据访问使用 `JdbcTemplate`，schema 只由 `iboot-db-init` 的 Flyway 迁移创建，最新迁移为 `V21`。AI 服务已配置 `iboot.logging.operate-log-table`，因此 `@Log` 可直接写共享审计表。

AgentScope Java 2.0.1 自带 `skill` 包（`SkillBox`、`AgentSkillRepository`、`ClasspathSkillRepository`、`MarkdownSkillParser`），但 `SkillBox` 会引入技能加载工具。本项目完成判据要求「技能只扩提示词，不扩工具集」，因此 v1 只复用其 SKILL.md 解析能力，不启用 SkillBox 工具。

RBAC 表由 `iboot-system` 拥有，所有服务对其只读；AI 服务尚未登记为消费方。路线图 A1 要求「只有一名审核人时提交默认不可用」，需要判断除提交者外是否还有具备审核权限的用户。

## Goals / Non-Goals

**Goals:**

- 内置技能随 classpath 分发，用户技能入库，二者用来源前缀隔离。
- 全局技能两阶段治理：审核 `APPROVED`、发布 `PUBLISHED`，服务端强制四眼。
- 运行时只把技能内容追加到系统提示词，工具白名单、写操作确认与身份传递完全不变。
- 技能状态、权限与审计在本地开发环境可完整验证。

**Non-Goals:**

- MCP 客户端、Agent Graph、跨服务 Agent 化。
- 技能资源包、zip、附件、脚本或任何代码执行。
- 技能市场、搜索、评分、跨租户隔离。
- 与 Claude Code 技能格式的完整兼容；v1 只取 `name`/`description`/正文。

## Decisions

### 1. 运行时采用提示词拼接，不启用 SkillBox

`AgentScopeRuntime` 在构建 `ReActAgent` 前，把所选技能按固定格式追加到 `sysPrompt`：

```
## Skills
<skill id="builtin.user-directory">
...
</skill>
```

并明确告知模型：技能只提供方法与约束，不能改变工具权限，不能要求跳过确认。工具注册仍只来自 `AgentToolRegistry.allowed(agent.toolAllowlist())`。

**备选**：使用 `ReActAgent.Builder.skillRepositories(...)` / `SkillBox`。它带来技能加载工具或元数据工具，扩大工具面，与 `ai-agent` 的完成判据冲突；且 `skillCodeExecutionEnabled` 需要额外关闭。v1 不采用，A2/A3 再评估。

SKILL.md 的解析复用 `MarkdownSkillParser.parse`，保证内置与用户技能使用同一格式；只读取 frontmatter 的 `name`/`description` 与正文，不读取资源文件。

### 2. 数据模型与标识

新增 `ai_skill`：

| 列 | 说明 |
|---|---|
| `id` | 自增主键 |
| `content` | SKILL.md 全文，`mediumtext` |
| `name` / `description` | 从 frontmatter 解析后冗余存储，便于列表 |
| `visibility` | `GLOBAL` / `PRIVATE` |
| `owner_id` | 创建者用户 ID |
| `status` | `DRAFT` / `PENDING` / `APPROVED` / `REJECTED` / `PUBLISHED` / `SUSPENDED` |
| `reviewer_id` / `reviewed_at` / `review_comment` | 审核结果 |
| `publisher_id` / `published_at` | 发布结果 |
| `suspended_by` / `suspended_at` | 下架操作人 |
| `deleted` / `create_time` / `update_time` | 逻辑删除与时间 |

外部标识在服务层计算：`global.<id>`、`user.<ownerId>.<id>`；内置为 `builtin.<目录名>`。不使用用户输入的 slug，避免重名与遮蔽；显示名允许重复。

索引：`(visibility, status, deleted)` 支撑可用清单与审核队列，`(owner_id, visibility, deleted)` 支撑「我的技能」与私有配额计数。

`ai_agent_run` 增加可空 `skill_ids_json`，记录本次运行实际使用的技能标识；旧数据为 `NULL`，按未使用技能处理。

### 3. 状态机与并发

状态转换集中在领域枚举/服务方法中，数据库更新使用 `UPDATE ... WHERE id = ? AND status = ? AND deleted = 0`，受影响行数为 0 时返回 409。这样并发审核、重复发布与「编辑后仍在审核」都会被原子地拒绝。

- `DRAFT`：所有者可编辑、删除、提交；编辑保持 `DRAFT`。
- `PENDING`：所有者编辑后回到 `PENDING`（内容更新，重新审核）；不能发布。
- `APPROVED`：所有者编辑后回到 `PENDING`；具备 `ai:skill:publish` 可发布；管理权限可下架。
- `REJECTED`：所有者编辑后回到 `PENDING`，等待再次审核。
- `PUBLISHED`：所有者编辑后回到 `PENDING` 并立即退出他人可用集；管理权限可下架。
- `SUSPENDED`：仅管理权限可恢复为 `PUBLISHED` 或删除；所有者不能编辑，避免绕过下架。
- `PRIVATE` 技能不走审核，创建/编辑即为 `PUBLISHED`，仅所有者可见可用；删除为逻辑删除。

### 4. 四眼原则与审核人可用性

- 审核服务在事务内校验 `reviewerId != ownerId`，并再次校验 `ai:skill:review`；自审返回 403，状态与审核字段不变。
- 提交全局技能前，查询除提交者外是否还有具备 `ai:skill:review` 的用户。实现为 `iboot-ai` 对 RBAC 表的窄只读查询，并在 `docs/zh/23 §11.12.2` 登记消费契约：

| 表 | 列 | 用途 |
|---|---|---|
| `sys_user` | `id`、`status`、`deleted` | 有效用户 |
| `sys_user_role` | `user_id`、`role_id` | 用户与角色关联 |
| `sys_role` | `id`、`status`、`deleted` | 有效角色 |
| `sys_role_menu` | `role_id`、`menu_id` | 角色与权限项关联 |
| `sys_menu` | `permission`、`status`、`deleted` | 权限码 |

**备选**：在 `iboot-system` 新增「按权限查用户」接口。它更符合服务边界，但会引入新的跨服务契约、网关路由与权限面；本轮只为一次布尔判断，直接只读更小。若后续出现更多跨服务权限查询，再收敛为系统服务接口。

### 5. API 与权限

控制器挂在 `/api/ai/skills`，全部方法要求登录态，权限码如下：

| 操作 | 权限 |
|---|---|
| 查询可用技能、运行中选择技能 | `ai:skill:use` |
| 创建、编辑、删除自己的技能、提交审核 | `ai:skill:create` |
| 查看待审核队列、通过/驳回 | `ai:skill:review` |
| 发布 `APPROVED` 技能 | `ai:skill:publish` |
| 查看全部、下架、恢复、删除他人技能 | `ai:skill:manage` |

主要端点：`GET /available`、`GET /mine`、`GET /pending`、`GET /all`、`GET /{id}`、`POST`、`PUT /{id}`、`DELETE /{id}`、`POST /{id}/submit`、`POST /{id}/review`、`POST /{id}/publish`、`POST /{id}/suspend`、`POST /{id}/restore`、`GET /reviewer-availability`。

`reviewer-availability` 只返回当前用户提交全局技能所需的布尔值与原因，不暴露其他用户信息。

### 6. 运行时装配

`AgentChatRequest` 增加可选 `skillIds`。`AgentRunService.stream` 在写入运行记录前：

1. 解析并校验所有技能：内置、`PUBLISHED` 全局、本人私有；任一不可用即抛 400/403，不创建运行。
2. 生成技能快照并固定到 `AgentDefinition`（新增 `List<SkillSnapshot> skills`，默认空）。
3. 把技能标识写入 `ai_agent_run.skill_ids_json`。
4. `AgentScopeRuntime` 拼接提示词；总技能字符数受 `iboot.ai.skill.max-prompt-chars` 限制，超限拒绝运行。

确认接口不重新调用模型，因此不需要重新解析技能；快照只在启动时生效。

### 7. 内置技能与配置

- 目录：`iboot-ai/src/main/resources/skills/<key>/SKILL.md`。
- 启动时由 `BuiltinSkillCatalog` 扫描并解析，内存中不可变；不提供修改接口。
- v1 内置两个与既有工具对应的技能：`user-directory`（查询用户与数据范围）与 `backup-status`（查询备份状态）。
- 配置项：`iboot.ai.skill.private-limit`（默认 20）、`max-content-bytes`（默认 65536）、`max-prompt-chars`（默认 32768）。

### 8. 审计

审核、发布、下架、恢复与自审拒绝都通过 `@Log` 写操作日志；`ai_skill` 同时保存审核人、发布人、下架人与时间。自审拒绝不改变业务字段，但操作日志留有记录。技能内容本身不写入操作日志，避免日志膨胀与敏感文本扩散。

### 9. 迁移与菜单

新增 `V22__ai_skill.sql`：

- 建 `ai_skill` 表与索引。
- `ai_agent_run` 增加 `skill_ids_json`。
- 菜单 `9807`「技能库」挂在 `9800` 下，`/ai/skills`，组件 `ai/SkillLibraryView`，权限 `ai:skill:use`；`9808`–`9812` 为创建、审核、发布、管理按钮权限；授权给 `role_id=1`。
- 迁移只做前向变更；回滚靠下线门户入口并保留表，不写 `DROP TABLE`。

`scripts/mysql-table-grants.tsv` 增加 `iboot_ai ai_skill INSERT,UPDATE,DELETE`。

## Risks / Trade-offs

- **RBAC 只读契约扩大** → 只登记五张表的必要列，新增契约测试；若系统域表结构变化，同批发布并更新 §11.12.2。
- **技能提示注入** → 全局技能必须审核，私有技能仅所有者可用；提示词用分隔标签并声明技能不改变工具权限；工具注册与确认仍在代码路径上强制。
- **上下文与 token 成本** → 单技能与总提示词双重上限，技能内容计入现有配额；超限拒绝运行而不是截断。
- **并发审核/发布** → 状态条件更新，冲突返回 409，不做最后写入获胜。
- **内置技能只读** → 只能随版本发布；不做热加载，避免运行中格式漂移。
- **系统只有一名审核人** → 提交被拒绝并提示；不自动自审，不降级四眼原则。
- **菜单权限与审核角色的组合** → 审核、发布角色需要同时具备 `ai:skill:use` 才能进入技能库页面；迁移文档中写明该角色配置要求。

## Migration Plan

1. 执行 `iboot-db-init` 应用 V22，创建表、列、菜单与授权矩阵。
2. 重新构建并启动 `iboot-ai`，确认内置技能加载、技能接口与智能体运行正常。
3. 构建门户，发布技能库页面与运行页技能选择。
4. 回归：四眼、状态机、即时下架、运行快照、旧请求不带 `skillIds` 的兼容性。
5. 回滚：回退 `iboot-ai` 与门户版本；保留 `ai_skill` 表与 `skill_ids_json` 列，不影响旧版本运行。菜单可通过 SQL 置为隐藏。
