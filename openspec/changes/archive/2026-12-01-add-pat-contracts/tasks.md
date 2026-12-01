# Tasks

## 1. PAT 提供者契约

- [x] 1.1 扩展 `AuthContractBase`：加入 `PersonalAccessTokenController`，新增 `@MockitoBean PersonalAccessTokenService`，在 `@BeforeEach` 设置 `userId=7`、`pat=false` 的安全上下文，并在 `@AfterEach` 清除；按 JavaDoc 规范更新类注释；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-auth clean test -Dtest=AuthTest` 仍通过。
- [x] 1.2 新增 `iboot-auth/src/test/resources/contracts/tokens/` 下三个契约：签发、列表、撤销；断言 CloudEvents + `Result` 信封与 CLI 读取的 `id`/`name`/`scopes`/`token`/`status`；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-auth clean test -Dtest='AuthTest,TokensTest'` 通过（生成类名不符时调整过滤）。
- [x] 1.3 安装包含 PAT 契约的 auth 桩；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-auth -DskipTests install` 成功，且本地仓库的 `iboot-auth-1.0.0-stubs.jar` 包含 `tokens` 契约。

## 2. CLI 消费者测试

- [x] 2.1 在 `iboot-cli/pom.xml` 增加 `spring-cloud-starter-contract-stub-runner` 测试依赖与 surefire `maven.repo.local`；新增 `PatContractTest`，用 auth 桩构造真实 `GatewayClient`，覆盖签发、列表、撤销并断言 `ApiResponse`；测试类按 JavaDoc 规范注释；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-cli test -Dtest=PatContractTest` 通过。

## 3. 持续集成与文档

- [x] 3.1 更新 `.github/workflows/regress.yml`：auth 提供者过滤加入 `TokensTest`；新增 CLI 消费者步骤 `-pl iboot-cli test -Dtest=PatContractTest`；验证：在本地按 CI 顺序执行这些命令全部通过，PR 上的 regress 检查通过。
- [x] 3.2 更新文档 29 中英版：增加 CLI → auth 的 PAT 边、提供者/消费者命令；在 `ROADMAP.md` 的 M1 契约测试状态中补充 PAT；同步 i18n 锁；验证：`python3 scripts/check_docs_i18n.py` 通过。

## 4. 集成验证

- [x] 4.1 按 CI 顺序完整执行：默认 `install` → 预热 → `-Pcontract` 安装桩 → auth 提供者测试（含 PAT）→ CLI 消费者测试 → 既有契约测试；验证：全部命令退出码为 0。
- [x] 4.2 运行 `openspec validate "add-pat-contracts" --strict` 与 `openspec status --change "add-pat-contracts"`；验证：无错误，所有必需工件为 done。

## Workflow follow-up

- 创建功能分支并提交，使用 `gh pr create --base master` 创建 PR。
- 合并后更新本地 `master`，并确认 `openspec list` 无遗留进行中变更。
- 按项目惯例单独提交归档变更并创建 PR，归档后同步主规格。
