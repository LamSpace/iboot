# Tasks

## 1. JWKS 提供者契约

- [x] 1.1 新增仅用于测试的固定 Nimbus `RSAKey` JSON（`iboot-auth/src/test/resources/jwks/test-rsa-key.json`），并新增 `JwksContractBase`：用最小授权服务器配置（`OAuth2AuthorizationServerConfigurer`、固定 `JWKSource`、`AuthorizationServerSettings`、内存版 OAuth2 服务）暴露 `/oauth2/jwks`，不连接数据库或 Redis；测试类按 JavaDoc 规范注释；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-auth test-compile -DskipTests` 通过。
- [x] 1.2 新增 `iboot-auth/src/test/resources/contracts/oidc/jwks.yml`，断言 `keys` 数组与 `kty`/`kid`/`use`/`alg`/`n`/`e`；在 auth 的 SCC 配置中增加 `baseClassMappings`，把 `.*oidc.*` 映射到 `JwksContractBase`；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-auth clean test -Dtest='AuthTest,OidcTest'` 通过（生成类名不符时调整过滤）。
- [x] 1.3 安装包含 JWKS 契约的 auth 桩；验证：`mvn -s /home/lam/repo/settings.xml -Pcontract -pl iboot-auth -DskipTests install` 成功，且本地仓库的 `iboot-auth-1.0.0-stubs.jar` 包含 `oidc` 契约。

## 2. JWKS 消费者测试

- [x] 2.1 在 `iboot-kernel/pom.xml` 增加 `spring-cloud-starter-contract-stub-runner` 测试依赖与 surefire `maven.repo.local`；新增 `JwkSetProviderContractTest`，用 auth 桩构造 `JwkSetProvider`，断言 `resolve("test-kid")` 返回非空公钥且缓存大小为 1；测试类按 JavaDoc 规范注释；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-kernel test -Dtest=JwkSetProviderContractTest` 通过。

## 3. 持续集成与文档

- [ ] 3.1 更新 `.github/workflows/regress.yml`：提供者步骤 auth 过滤加入 `OidcTest`；在契约阶段前预热 kernel 的 `JwkSetProviderTest`；新增 kernel 消费者步骤 `-pl iboot-kernel test -Dtest=JwkSetProviderContractTest`；验证：在本地按 CI 顺序执行这些命令全部通过，PR 上的 regress 检查通过。
- [x] 3.2 更新文档 29 中英版：增加 auth → 资源服务器的 JWKS 边、提供者/消费者命令；在 `ROADMAP.md` 的 M1 契约测试状态中补充 JWKS；同步 i18n 锁；验证：`python3 scripts/check_docs_i18n.py` 通过。

## 4. 集成验证

- [x] 4.1 按 CI 顺序完整执行：默认 `install` → 预热 → `-Pcontract` 安装桩 → auth 提供者测试（含 JWKS）→ kernel 消费者测试 → 既有契约测试；验证：全部命令退出码为 0。
- [x] 4.2 运行 `openspec validate "add-jwks-contract" --strict` 与 `openspec status --change "add-jwks-contract"`；验证：无错误，所有必需工件为 done。

## Workflow follow-up

- 创建功能分支并提交，使用 `gh pr create --base master` 创建 PR。
- 合并后更新本地 `master`，并确认 `openspec list` 无遗留进行中变更。
- 按项目惯例单独提交归档变更并创建 PR，归档后同步主规格。
