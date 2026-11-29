# Tasks

## 1. Spike：SCC 在 Boot 4.0.3 上跑通最小闭环

- [x] 1.1 根 `pom.xml` 增加 `spring-cloud-contract.version=5.0.3`（5.0.0 的 `convert` 在 Maven 3.9.16 下失败）与插件 `pluginManagement`，并把 RestAssured 提升到 7.0.0；`iboot-system` 启用插件并加 `spring-cloud-starter-contract-verifier`（test）；验证 `mvn -pl iboot-system -DskipTests install` 成功且安装产物含 stubs。
- [x] 1.2 `iboot-system` 写最小 `leave-quota/deduct.yml` 与 `SystemContractBase`（`@WebMvcTest` + mock 应用服务 + 内部令牌属性 + RestAssured `MockMvc`）；验证 `mvn -pl iboot-system clean test -Dtest=Leave_quotaTest` 通过。
- [x] 1.3 `iboot-workflow` 加 `spring-cloud-starter-contract-stub-runner`（test）与 `HttpLeaveQuotaContractTest`（`StubRunnerExtension` + 真实客户端）；验证 `mvn -pl iboot-workflow test -Dtest=HttpLeaveQuotaContractTest` 通过。
- [x] 1.4 `iboot-gateway` 加 stub-runner，写 `GatewayContractTest` 验证 `lb://iboot-system` 能解析到契约桩；验证该测试通过。

## 2. 提供者契约与构建期验证

- [x] 2.1 补齐 `leave-quota` 的 `deduct.yml` 与 `query.yml`：断言 `X-Internal-Token`、`TX_XID`、请求体与 `totalCount/usedCount/frozenCount/remainingCount`；验证 `Leave_quotaTest` 覆盖两条契约并通过。
- [x] 2.2 `iboot-system` 增加 `auth/scope.yml` 与 `SystemContractBase` 的 scope mock，断言 CloudEvents 信封下的 `userId/username/dataScope`；验证 `AuthTest` 通过。
- [x] 2.3 `iboot-auth` 启用插件并增加 `auth/logout.yml` 与 `AuthContractBase`，断言 200 与统一响应结构；验证 `mvn -pl iboot-auth clean test -Dtest=AuthTest` 通过。

## 3. 消费者契约测试

- [x] 3.1 扩展 `HttpLeaveQuotaContractTest` 覆盖扣减与查询：调用真实 `HttpLeaveQuotaClient`，断言额度快照与请求头；验证测试通过，且现有 `HttpLeaveQuotaClientTest` 仍通过。
- [x] 3.2 完成 `GatewayContractTest`：经 `lb://` 路由访问 `/api/auth/logout` 与 `/api/auth/scope`，断言状态、响应信封与提供者归属；验证 `mvn -pl iboot-gateway test -Dtest=GatewayContractTest` 通过。

## 4. CI 契约门禁

- [x] 4.1 `.github/workflows/regress.yml` 在 `mvn -DskipTests install` 后增加契约步骤（提供者 `clean test`、workflow 消费者 `*ContractTest`；网关契约测试随既有 `mvn -pl iboot-gateway test` 执行）；验证工作流 YAML 可解析，且本地逐条执行相同命令全部通过。

## 5. 双语文档与路线图

- [x] 5.1 新增 `docs/zh/29-消费者驱动契约测试.md` 与英文镜像 `docs/en/29-consumer-driven-contract-testing.md`，登记到 `docs/en/i18n-lock.json` 与两侧 `README` 索引；验证 `python3 scripts/check_docs_i18n.py` 通过。
- [x] 5.2 更新 `ROADMAP.md`：M1 移入 Micro Service Native「已完成」，服务边更正为 `workflow → system`、`gateway → auth/system`，注明 `workflow → notify` 为 RocketMQ 消息边、不在 CDCT 范围；验证文中无遗留的错误边描述。

## 6. 集成验证

- [x] 6.1 本地按文档命令完整执行契约链路（install → 提供者验证 → workflow 消费者 → gateway 消费者），确认全部通过且失败输出能定位到契约与字段。
- [x] 6.2 运行 `python3 scripts/check_docs_i18n.py` 与相关模块测试，确认文档检查与既有测试无回归。

## Workflow follow-up

- 在 `feat/contract-testing` 分支提交，推送并创建 PR，CI 通过后合并到 `master`。
- 按项目流程归档本 OpenSpec 变更。
