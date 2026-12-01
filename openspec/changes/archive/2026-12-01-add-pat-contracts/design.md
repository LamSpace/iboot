# Design

## Context

参见 `proposal.md` 的 Why。当前 `AuthContractBase` 只装配 `AuthController`；`PersonalAccessTokenController` 依赖 `PersonalAccessTokenService`，并通过 `SecurityUtils.getCurrentUserId()` 与 `SecurityUtils.isPersonalAccessToken()` 读取安全上下文。

CLI 的 `GatewayClient` 用 `java.net.http.HttpClient` 发送请求，`Context` 校验基址必须是 HTTPS 或 loopback HTTP；`ApiResponse` 已解包 CloudEvents + `Result`。

## Goals / Non-Goals

**Goals:**

- 用真实 `PersonalAccessTokenController` 验证 PAT 三个端点的契约。
- 用真实 `GatewayClient` 验证 CLI 对签发、列表、撤销响应的解析。
- 保持 auth 现有登出契约与安全配置不变。

**Non-Goals:**

- 不覆盖 OIDC token 端点或门户 TS 客户端。
- 不覆盖“PAT 不能管理 PAT”的授权分支；它由 `PersonalAccessTokenControllerTest` 覆盖。
- 不引入新的生产配置或 API。

## Decisions

### 扩展 `AuthContractBase`，而不是新建基类

在 `AuthContractBase` 的 `@WebMvcTest(controllers = ...)` 中加入 `PersonalAccessTokenController`，新增 `@MockitoBean PersonalAccessTokenService`，并在 `@BeforeEach` 设置交互式会话的安全上下文：

- principal 为 `Map`，包含 `userId=7`、`username=tester`、`pat=false`；
- `@AfterEach` 清除 `SecurityContextHolder`，避免污染其它生成测试。

PAT 端点没有 `@PreAuthorize`，因此不需要方法安全；`AuthContractBase` 的 permit-all 过滤链足够。

备选方案是用 SCC `baseClassMappings` 为 PAT 建独立基类。不采用：PAT 控制器与 `AuthController` 共享同一个轻量上下文，独立基类只会增加插件配置复杂度。

### 契约只断言 CLI 读取的字段

- 签发：`POST /api/auth/tokens`，请求体 `{name, expiresDays, scopes}`；响应断言 `data.code`、`data.data.id`、`data.data.name`、`data.data.token`、`data.data.scopes`。
- 列表：`GET /api/auth/tokens`；响应断言 `data.data` 数组的 `id`、`name`、`status`、`scopes`。
- 撤销：`DELETE /api/auth/tokens/42`；响应断言 `data.code` 与 `data.message=撤销成功`。

请求头包含 `Authorization: Bearer test-token` 与 `Accept-Version: 1`，与 `GatewayClient` 实际发送一致。`createdAt`、`expiresAt`、`lastUsedAt` 等时间字段不作为契约断言，避免格式漂移。

### CLI 消费者测试直接使用 `GatewayClient`

在 `iboot-cli` 新增 `PatContractTest`：

- 用 `StubRunnerExtension` 下载 `com.iboot:iboot-auth:1.0.0:stubs`；
- 用 `new Context("test", stubUrl, stubUrl, "iboot-cli", ...)` 构造上下文（stub 为 loopback HTTP，允许）；
- 用 `new GatewayClient(context, () -> "test-token")` 调用签发、列表、撤销；
- 断言 `ApiResponse.success()` 与 `data` 字段。

不通过 picocli 命令测试：命令层还包含输出格式与写保护，协议边界在 `GatewayClient`。

CLI POM 增加 `spring-cloud-starter-contract-stub-runner` 测试依赖与 surefire `maven.repo.local`，与其它消费者模块一致。

### 提供者与消费者测试数据固定

`AuthContractBase` 的 `@BeforeEach` 为 `PersonalAccessTokenService` 返回固定结果：

- `create(7L, "ci", 30L, List.of("user:list"))` → `PersonalAccessTokenCreated(42L, "ci", ..., "jwt-token", ...)`
- `list(7L)` → 一条 `PersonalAccessTokenSummary(1L, "ci", ..., ACTIVE, ...)`
- `revoke(7L, 42L)` 默认无返回值

契约与消费者测试使用同一组值。

### CI 增加 auth PAT 提供者与 CLI 消费者

- 提供者：auth 过滤改为 `AuthTest,TokensTest`（生成类名以实际为准）。
- CLI 消费者：`mvn -pl iboot-cli test -Dtest=PatContractTest`。
- 桩安装步骤已包含 auth，不需要新增模块。

## Risks / Trade-offs

- [安全上下文未清理导致后续生成测试以 userId=7 运行] → `@AfterEach` 清除；现有登出契约不依赖用户上下文。
- [`Context` 拒绝非 loopback HTTP 的桩地址] → 使用 `http://localhost:PORT`；若 stub runner 返回 `127.0.0.1` 同样允许。
- [`GatewayClient` 解包与 auth 信封不一致] → 先用提供者契约验证信封，再跑消费者测试；失败时检查 `ResponseDecoder`。
- [时间字段格式变化] → 契约不断言时间字段，只锁 CLI 实际读取的字段。
- [PAT 明文出现在契约桩和测试中] → 使用测试值 `jwt-token`，不涉及真实令牌。
