# Tasks

## 1. 数据模型与迁移

- [x] 1.1 新增 `iboot-db-init/src/main/resources/db/migration/V22__ai_skill.sql`：建 `ai_skill` 表与索引，`ai_agent_run` 增加 `skill_ids_json`，插入菜单 `9807`–`9812` 与 `sys_role_menu` 授权；验证：在本地 db-init 上执行迁移成功，`information_schema` 能查到表与列
- [x] 1.2 扩展 `AgentSchemaMigrationTest`，覆盖 `ai_skill` 表、关键索引、`skill_ids_json` 可空列与重复迁移幂等；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai -Dtest=AgentSchemaMigrationTest test` 通过
- [x] 1.3 在 `scripts/mysql-table-grants.tsv` 增加 `iboot_ai ai_skill INSERT,UPDATE,DELETE`，并在 `docs/zh/23` §11.12.2 与 `docs/en/23` 登记 `iboot-ai` 对 RBAC 五张表的只读列契约；验证：`scripts/check-docs-i18n.sh` 通过，且 `grep ai_skill scripts/mysql-table-grants.tsv` 有输出
- [x] 1.4 实现 `AiSkillRepository`（`JdbcTemplate`）：按来源/状态/所有者查询、私有数量计数、带状态条件的更新、逻辑删除、清空/记录审核与发布字段；验证：新增 Testcontainers 仓储测试覆盖可用清单、编辑后退出可用集与并发状态更新返回 0
- [x] 1.5 实现 `BuiltinSkillCatalog`，扫描 `iboot-ai/src/main/resources/skills/*/SKILL.md` 并用 `MarkdownSkillParser` 解析；新增两个内置技能 `user-directory`、`backup-status`；验证：单元测试断言 ID 为 `builtin.*`、正文可读、重复启动不重复注册

## 2. 后端治理与接口

- [x] 2.1 实现技能领域模型：`SkillVisibility`、`SkillStatus`、`SkillDefinition`、状态转换方法；私有技能创建即 `PUBLISHED`，全局从 `DRAFT` 开始；验证：状态机单元测试覆盖允许/禁止转换
- [x] 2.2 实现 `SkillApplicationService`：创建、编辑、删除、提交、审核、发布、下架、恢复、我的/可用/待审核/全部列表；所有状态变更使用条件更新；验证：服务单测覆盖状态机、非所有者修改被拒、非法转换 409
- [x] 2.3 实现四眼原则与提交前置检查：`reviewerId != ownerId`、无审核权限 403、除提交者外无审核人时拒绝提交；查询 RBAC 有效用户/角色/菜单计数；验证：服务单测覆盖自审被拒且状态不变、单审核人提交被拒
- [x] 2.4 实现 SKILL.md 内容校验与配额：frontmatter 必填 `name`/`description`、单文件纯文本、`max-content-bytes`、`private-limit`；验证：单测覆盖缺 frontmatter、超限、配额耗尽、附件/zip 被拒
- [x] 2.5 实现 `/api/ai/skills/**` 控制器与 DTO：权限码、`@Log` 审计、错误码映射；`reviewer-availability` 只返回布尔值与原因；验证：控制器测试覆盖无权限 403、自审 403、审核/发布成功、非法转换 409
- [x] 2.6 更新 `docs/zh/22-AI 工作台操作指南.md` 与 `docs/en/22-ai-workbench-guide.md` 的技能库使用、审核流程、权限与配额说明；验证：`scripts/check-docs-i18n.sh` 通过

## 3. 运行时集成

- [x] 3.1 扩展 `AgentDefinition` 增加技能快照列表（默认空），实现 `SkillPromptRenderer` 按固定分隔格式拼接技能；验证：渲染单测覆盖空技能、多技能、保留顺序与总长度限制
- [x] 3.2 `AgentChatRequest` 增加可选 `skillIds`；`AgentRunService.stream` 在写运行记录前解析/校验技能、固定快照并写入 `ai_agent_run.skill_ids_json`；验证：扩展 `AgentRunServiceTest` 覆盖带技能、无技能、不可用技能不创建运行
- [x] 3.3 `AgentScopeRuntime` 把技能内容追加到 `sysPrompt`，不注册任何技能工具、不开启代码执行；验证：运行时提示词单测断言工具集与 `toolAllowlist` 不变
- [x] 3.4 兼容性与快照测试：旧请求不带 `skillIds` 行为不变；运行中编辑/下架技能不影响当前运行；验证：`AgentRunServiceTest` 与仓储测试通过
- [x] 3.5 在 `docs/zh/22` 与 `docs/en/22` 补充运行期技能选择、快照与「技能不扩工具集」的边界；验证：`scripts/check-docs-i18n.sh` 通过

## 4. 门户

- [x] 4.1 新增 `iboot-portal/src/api/skill.ts` 与路由 `/ai/skills`，菜单组件指向 `ai/SkillLibraryView`；验证：`cnpm run build` 通过，路由可访问
- [x] 4.2 实现 `SkillLibraryView.vue`：可用/我的/待审核/全部标签页，创建编辑、提交、审核、发布、下架、恢复、删除按钮按权限与状态显示；验证：`cnpm run build` 与 `cnpm run lint` 通过
- [x] 4.3 在 `AgentChatView.vue` 增加可用技能多选，运行请求携带 `skillIds`；验证：`cnpm run build` 通过，未选技能时请求体与现状一致
- [x] 4.4 补充 `locales/zh-CN/ai.json` 与 `locales/en-US/ai.json` 的技能库文案；验证：`cnpm run build` 与 `cnpm run check:ui` 通过

## 5. 回归与收口

- [x] 5.1 新增 `scripts/regress/skill-library.sh`：用两个账号覆盖提交、自审拒绝、第二账号审核、发布、编辑回退、下架即时消失；验证：脚本在本地 `dev-init.sh` 环境跑通
- [x] 5.2 更新 `README.md`、`ROADMAP.md`（A1 移入已完成）与 `docs/zh/01`、`docs/en/01` 的能力描述；验证：`scripts/check-docs-i18n.sh` 通过
- [x] 5.3 运行后端全量检查：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai,iboot-db-init test`；验证：测试全部通过
- [x] 5.4 运行前端与文档检查：`cd iboot-portal && cnpm run build && cnpm run lint`，再于仓库根执行 `scripts/check-docs-i18n.sh`；验证：命令均退出 0
- [x] 5.5 运行 `openspec validate add-ai-skill-library --strict`；验证：无错误与警告

## Workflow follow-up

- 上线前用现有云端评测基线跑「带 / 不带用户技能」两份对照，确认工具选择准确率未被用户技能扰动；该步骤需要真实模型配额，不阻塞本地实现与验收。
- 实施与验收完成后归档该变更。
