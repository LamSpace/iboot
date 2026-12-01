# Tasks

## 1. P0：提供者契约调整

- [x] 1.1 从 `iboot-system/src/test/resources/contracts/auth/scope.yml` 移除 `Accept-Version` 请求头匹配，并在 `description` 中注明消费者为 ai/monitor/file/job 与网关；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-system clean test -Dtest=AuthTest` 通过。
- [x] 1.2 安装更新后的桩到本地仓库；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-system -DskipTests install` 成功，且本地仓库存在 `iboot-system-1.0.0-stubs.jar`。

## 2. P0：四个消费者接入 scope 契约

- [x] 2.1 在 `iboot-ai`、`iboot-monitor`、`iboot-file`、`iboot-job` 的 POM 中增加 `spring-cloud-starter-contract-stub-runner` 测试依赖，并在 surefire 配置中设置 `maven.repo.local=${settings.localRepository}`；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai,iboot-monitor,iboot-file,iboot-job test-compile -DskipTests` 通过。
- [x] 2.2 在 `iboot-ai` 新增 `PermissionScopeContractTest`，用 `iboot-system` 桩调用 `fetchCurrentUserScope()`，断言 `userId=101`、`superAdmin=false`；测试类按 JavaDoc 规范注释；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-ai test -Dtest=PermissionScopeContractTest` 通过。
- [x] 2.3 在 `iboot-monitor` 新增同名契约测试，断言 `dataScope=4`、`deptId=2`、`visibleDeptIds=[2,3]`、`superAdmin=false`；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-monitor test -Dtest=PermissionScopeContractTest` 通过。
- [x] 2.4 在 `iboot-file` 新增同名契约测试，断言与 monitor 相同的字段；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-file test -Dtest=PermissionScopeContractTest` 通过。
- [x] 2.5 在 `iboot-job` 新增同名契约测试，断言与 monitor 相同的字段；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-job test -Dtest=PermissionScopeContractTest` 通过。
- [x] 2.6 更新 `docs/zh/29-消费者驱动契约测试.md` 与 `docs/en/29-consumer-driven-contract-testing.md`：服务边表增加四个 scope 消费者，说明 `Accept-Version` 匹配调整与本地命令；同步 `docs/en/i18n-lock.json`；验证：`python3 scripts/check_docs_i18n.py` 通过。

## 3. P1：额度划转提供者契约

- [x] 3.1 新增 `iboot-system/src/test/resources/contracts/leave-quota/transfer-try.yml`：POST `/internal/leave/quota/transfer/try`，请求头 `Content-Type`、`X-Internal-Token`、`TX_XID`，响应断言 `code=200`、`data.transferId`、`data.status=TRYING`；验证：契约文件被 `-Pcontract` 生成测试识别。
- [x] 3.2 扩展 `SystemContractBase`：把 `InternalLeaveQuotaTransferController` 加入 `@WebMvcTest(controllers = ...)`，新增 `@MockitoBean LeaveQuotaTransferTccAction` 并在 `@BeforeEach` 让 `tryTransfer` 返回 `true`；按 JavaDoc 规范更新类注释；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-system clean test -Dtest='Leave_quota*Test,AuthTest'` 通过。
- [x] 3.3 重新安装包含划转契约的桩；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-system -DskipTests install` 成功。

## 4. P1：额度划转消费者测试

- [x] 4.1 在 `iboot-workflow` 新增 `HttpLeaveQuotaTransferContractTest`：绑定 `RootContext` XID，用 `SeataXidClientInterceptor` 与真实 `HttpLeaveQuotaTransferClient` 调用桩，断言成功响应被接受；测试类按 JavaDoc 规范注释；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-workflow test -Dtest='HttpLeaveQuotaContractTest,HttpLeaveQuotaTransferContractTest'` 通过。
- [x] 4.2 更新文档 29 中英版：增加划转 Try 边的契约位置、命令与失败分支边界（错误映射由单元测试覆盖）；同步 i18n 锁文件；验证：`python3 scripts/check_docs_i18n.py` 通过。

## 5. 持续集成

- [x] 5.1 更新 `.github/workflows/regress.yml`：提供者步骤的测试过滤包含新生成的划转测试类；新增 `-pl iboot-ai,iboot-monitor,iboot-file,iboot-job test -Dtest='PermissionScopeContractTest'` 步骤；workflow 消费者步骤加入 `HttpLeaveQuotaTransferContractTest`；验证：在本地按 CI 顺序执行这些命令全部通过，PR 上的 regress 检查通过。
- [x] 5.2 更新文档 29 中英版的 CI 章节，并在 `ROADMAP.md` 的 M1 状态中补充新增覆盖边；验证：`python3 scripts/check_docs_i18n.py` 通过，ROADMAP 相关段落与实现一致。

## 6. 集成验证

- [x] 6.1 按 CI 顺序完整执行：默认 `install` → 预热测试 → `-Pcontract` 安装桩 → 提供者契约测试 → 四个 scope 消费者测试 → workflow 与 gateway 消费者测试；验证：全部命令退出码为 0。
- [x] 6.2 运行 `openspec validate "expand-contract-coverage" --strict` 与 `openspec status --change "expand-contract-coverage"`；验证：无错误，所有必需工件为 done。

## Workflow follow-up

- 创建功能分支并提交，使用 `gh pr create --base master` 创建 PR。
- 合并后更新本地 `master`，并确认 `openspec list` 无遗留进行中变更。
- 按项目惯例单独提交归档变更并创建 PR，归档后同步主规格。
