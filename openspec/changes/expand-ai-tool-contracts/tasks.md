# Tasks

## 1. 修正登录日志调用目标

- [x] 1.1 在 `AiProperties.Agent` 增加 `monitorBaseUrl`（默认 `http://iboot-monitor`），在 `iboot-ai/src/main/resources/application.yml` 增加 `monitor-base-url: ${IBOOT_AI_AGENT_MONITOR_BASE_URL:https://iboot-monitor}`；按 JavaDoc 规范更新字段与访问器注释；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai test-compile -DskipTests` 通过。
- [x] 1.2 在 `AgentToolConfig` 增加 `monitorRestClient` Bean；`AdminApiClient` 构造器改为接收 admin 与 monitor 两个 `RestClient`，`queryLoginLogs` 改走 monitor；更新 `AdminApiClientTest`，断言登录日志请求发往 monitor 地址；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=AdminApiClientTest` 通过。
- [x] 1.3 更新 `docs/zh/10-后端配置详解.md`、`docs/en/10-backend-configuration.md`、`docs/zh/22-AI 工作台操作指南.md`、`docs/en/22-ai-workbench-guide.md`，增加 `monitor-base-url` 与 `IBOOT_AI_AGENT_MONITOR_BASE_URL` 说明；同步 i18n 锁；验证：`python3 scripts/check_docs_i18n.py` 通过。

## 2. system 管理端契约

- [x] 2.1 扩展 `SystemContractBase`：加入 `UserController`、`DeptController`、`MenuController`、`RoleController`，为 `UserMapper`、`UserApplicationService`、`ConfigApplicationService`、`DeptApplicationService`、`PostApplicationService`、`RoleApplicationService`、`MenuApplicationService` 增加 `@MockitoBean` 与列表/详情返回值；移除测试配置的 `@EnableMethodSecurity` 并在类注释说明契约测试不验证授权；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-system clean test -Dtest='AuthTest,Leave_quota*Test'` 仍通过。
- [x] 2.2 新增 `iboot-system/src/test/resources/contracts/admin/` 下五个契约：用户列表、部门列表、菜单列表、角色列表、角色详情；断言 CloudEvents 信封与消费者解析字段，角色详情包含 `menuIds`/`deptIds`；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-system clean test -Dtest=AdminTest` 通过（生成类名不符时调整过滤）。
- [x] 2.3 安装 system 桩并新增 `iboot-ai` 的 `AdminOrgSnapshotContractTest`，用桩调用真实 `AdminOrgSnapshotClient`，断言部门、菜单、角色与用户字段；在 `AdminApiContractTest` 中覆盖 `queryUsers`（monitor 部分在组 3 完成）；测试类按 JavaDoc 规范注释；验证：先 `mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-system -DskipTests install`，再 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest='AdminOrgSnapshotContractTest,AdminApiContractTest'` 通过。
- [x] 2.4 更新文档 29 中英版：服务边表增加 system 管理端五个接口，补充本地消费者命令；验证：`python3 scripts/check_docs_i18n.py` 通过。

## 3. monitor 登录日志契约

- [x] 3.1 在 `iboot-monitor/pom.xml` 增加 `spring-cloud-starter-contract-verifier` 测试依赖与 `contract` profile；新增 `MonitorContractBase`（`LogController`，Mock 登录/操作/运行日志应用服务，不启用方法安全）；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-monitor clean test -Dtest=Login_logTest` 在契约加入后通过。
- [x] 3.2 新增 `iboot-monitor/src/test/resources/contracts/login-log/login-list.yml`，断言分页信封与登录日志字段；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-monitor clean test -Dtest=Login_logTest` 通过。
- [x] 3.3 安装 monitor 桩，在 `iboot-ai` 完成 `AdminApiContractTest` 的 `queryLoginLogs` 场景，断言请求到达 monitor 桩且返回契约信封；验证：先 `mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-monitor -DskipTests install`，再 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=AdminApiContractTest` 通过。
- [x] 3.4 更新文档 29 中英版：增加登录日志边与 monitor 提供者；验证：`python3 scripts/check_docs_i18n.py` 通过。

## 4. job 备份契约

- [x] 4.1 在 `iboot-job/pom.xml` 增加 `spring-cloud-starter-contract-verifier` 测试依赖与 `contract` profile；新增 `JobContractBase`（`BackupController`，Mock `BackupApplicationService` 与 `RestoreDrillService`，不启用方法安全）；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-job clean test -Dtest=BackupTest` 在契约加入后通过。
- [x] 4.2 新增 `iboot-job/src/test/resources/contracts/backup/summary.yml` 与 `trigger.yml`，断言备份概览与触发备份的响应信封；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-job clean test -Dtest=BackupTest` 通过。
- [x] 4.3 安装 job 桩，新增 `iboot-ai` 的 `JobApiContractTest`，用桩调用真实 `JobApiClient`，断言备份概览与触发备份返回契约信封；验证：先 `mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-job -DskipTests install`，再 `mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=JobApiContractTest` 通过。
- [x] 4.4 更新文档 29 中英版：增加 job 备份边与命令；验证：`python3 scripts/check_docs_i18n.py` 通过。

## 5. 持续集成

- [x] 5.1 更新 `.github/workflows/regress.yml`：桩安装加入 monitor/job；在 `-Pcontract` 前预热 monitor/job 的 Surefire 依赖；提供者步骤加入 `AdminTest`、`Login_logTest`、`BackupTest`；新增 AI 消费者测试步骤 `AdminApiContractTest,AdminOrgSnapshotContractTest,JobApiContractTest`；验证：在本地按 CI 顺序执行这些命令全部通过，PR 上的 regress 检查通过。
- [x] 5.2 在 `ROADMAP.md` 的 M1 契约测试状态中补充 AI 工具边（system 管理端、monitor 登录日志、job 备份）；验证：段落与实现一致，`python3 scripts/check_docs_i18n.py` 通过。

## 6. 集成验证

- [x] 6.1 按 CI 顺序完整执行：默认 `install` → 预热 → `-Pcontract` 安装四个桩 → system/monitor/job/auth 提供者测试 → AI 消费者测试 → workflow/gateway 既有契约测试；验证：全部命令退出码为 0。
- [x] 6.2 运行 `openspec validate "expand-ai-tool-contracts" --strict` 与 `openspec status --change "expand-ai-tool-contracts"`；验证：无错误，所有必需工件为 done。

## Workflow follow-up

- 创建功能分支并提交，使用 `gh pr create --base master` 创建 PR。
- 合并后更新本地 `master`，并确认 `openspec list` 无遗留进行中变更。
- 按项目惯例单独提交归档变更并创建 PR，归档后同步主规格。
