# Tasks

## 1. 同步入口授权

- [x] 1.1 在 `GraphController` 注入 `PermissionScopeClient`，`assertEnabled()` 之后、调用 `GraphSyncService` 之前校验 `fetchCurrentUserScope().superAdmin()`；非超管抛 `GraphAccessDeniedException`，验证：`GraphControllerTest` 新增用例断言 403 且 `syncService.sync` 未被调用
- [x] 1.2 保持 `PermissionScopeUnavailableException` 的 503 失败关闭语义，确认 scope 不可用时不触发同步；验证：`GraphControllerTest` 新增用例断言 503 且无图写入
- [x] 1.3 更新 `GraphController` 类与方法 Javadoc，说明同步仅限超管、校验发生在读取 admin 之前；验证：Javadoc 与实现一致，`mvn -pl iboot-ai compile` 通过

## 2. 测试

- [x] 2.1 在 `GraphControllerTest` 中 mock `PermissionScopeClient`，覆盖超管同步 200、非超管 403、scope 不可用 503；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=GraphControllerTest` 通过
- [x] 2.2 复核 `GraphSyncServiceTest` 的原子性与幂等用例不受授权改动影响；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=GraphSyncServiceTest` 通过
- [x] 2.3 复核关闭态切片测试仍通过，避免新增 Bean 依赖破坏 `@WebMvcTest`；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=GraphControllerDisabledTest` 通过

## 3. 文档

- [x] 3.1 更新 `docs/zh/22-AI 工作台操作指南.md` 与 `docs/en/22-ai-workbench-guide.md` 的同步章节：全量同步仅限超管，非超管返回 403，只读查询仍用 `ai:graph:use`；验证：文档命令与代码行为一致
- [x] 3.2 更新排障表：非超管同步得到 403（而非 502 权限不足），超管晋升后最多等待 scope 缓存 60 秒；验证：中英文段落对应
- [x] 3.3 运行 `python3 scripts/check_docs_i18n.py`；验证：退出码 0

## 4. 集成验证

- [x] 4.1 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest='GraphControllerTest,GraphControllerDisabledTest,GraphSyncServiceTest'`；验证：全部通过
- [x] 4.2 运行 `openspec validate harden-graph-sync-authorization --strict`；验证：通过

## Workflow follow-up

- 实现完成并合并后归档变更，将 delta 同步到主规格 `openspec/specs/knowledge-graph/spec.md`。
- 更新 ROADMAP 中 M2 的边界问题处置记录。
