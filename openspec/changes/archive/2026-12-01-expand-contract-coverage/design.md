# Design

## Context

参见 `proposal.md` 的 Why。当前 `consumer-driven-contracts` 已有一套可用的 SCC 5.0.3 + RestAssured 7.0.0 工具链：

- 提供者契约位于 `iboot-system/src/test/resources/contracts` 与 `iboot-auth/src/test/resources/contracts`，由 `contract` Maven profile 生成测试和桩。
- 消费者通过 `StubRunnerExtension` 以 `LOCAL` 模式从本地仓库读取 `com.iboot:iboot-system:1.0.0:stubs`，并用真实客户端调用。
- 提供者测试由 `SystemContractBase` 提供 `@WebMvcTest` 装配，不需要数据库、注册中心或消息队列。

本变更不引入新的运行时依赖，也不改变生产接口；只扩展契约资源、消费者测试、POM 测试配置和 CI。

## Goals / Non-Goals

**Goals:**

- 用同一份 `auth/scope.yml` 契约覆盖 ai、monitor、file、job 四个消费者。
- 为额度划转 Try 增加提供者契约和 workflow 消费者测试。
- 让 CI 在合并请求阶段同时执行这两批消费者测试。

**Non-Goals:**

- 不覆盖 `ai → system` 管理端接口、`ai → job` 备份接口和 gateway 其余路由。
- 不引入 RocketMQ 消息契约或远程 stub 仓库。
- 不改变 SCC 插件 Realm、提供者测试 `clean` 与 CI 预热策略；这些是既有工程折衷。

## Decisions

### 复用现有 scope 契约，移除 `Accept-Version` 请求头匹配

`auth/scope.yml` 已断言 `userId`、`superAdmin`、`dataScope`、`deptId`、`visibleDeptIds`，正好覆盖四个客户端解析字段的并集。四个内部客户端实际只发送 `Authorization`，不发送 `Accept-Version`；契约应跟随消费者真实请求，因此移除该请求头匹配。

备选方案是给四个客户端补 `Accept-Version: 1`。不采用：契约应由消费者请求形状驱动，而不是为了匹配契约去改生产请求；网关消费者测试仍可发送该头，多余请求头不影响 WireMock 匹配。

### 消费者测试使用纯 JUnit + `StubRunnerExtension`，不启动 Spring 上下文

每个模块新增一个 `PermissionScopeContractTest`：

- 通过 `STUBS.findStubUrl("iboot-system")` 拼接 scope URL；
- 构造真实 `PermissionScopeClient`，调用 `fetchCurrentUserScope()`；
- ai 用 `AiProperties` 设置 scope URL；monitor/file/job 直接把桩 URL 传给构造器；
- 复用各模块现有 `PermissionScopeClientTest` 的安全上下文与请求上下文搭建方式（`UsernamePasswordAuthenticationToken` + `MockHttpServletRequest`），断言解析出的字段值。

不启动 Spring 上下文可以避开 Nacos、数据库和连接池，测试速度与现有单元测试一致。

### stub 从本地仓库解析，surefire 显式传递 `maven.repo.local`

四个消费者模块新增 `spring-cloud-starter-contract-stub-runner` 测试依赖，并在 surefire 中设置 `maven.repo.local=${settings.localRepository}`。这与 `iboot-workflow`、`iboot-gateway` 现有做法一致，避免 stub runner 回退到 `~/.m2/repository`。

### 划转契约只锁成功响应，失败分支留给单元测试

新增 `leave-quota/transfer-try.yml`：

- 请求：POST `/internal/leave/quota/transfer/try`，请求头 `Content-Type`、`X-Internal-Token`、`TX_XID`，请求体 `transferId/fromUserId/toUserId/year/count`；
- 响应：200，`code=200`，`data.transferId` 与 `data.status=TRYING`。

`HttpLeaveQuotaTransferClientTest` 已覆盖 400/409/503 映射；契约只验证消费者依赖的成功信封，避免为错误分支制造多份桩。

### 提供者基类挂载划转控制器并 mock TCC 动作

`SystemContractBase` 的 `@WebMvcTest(controllers = ...)` 增加 `InternalLeaveQuotaTransferController`，新增 `@MockitoBean LeaveQuotaTransferTccAction`，在 `@BeforeEach` 中让 `tryTransfer` 返回 `true`。`iboot.leave-quota.internal-token` 与 `seata.enabled=true` 已由现有 `@TestPropertySource` 提供，不需要新增配置。

workflow 侧新增 `HttpLeaveQuotaTransferContractTest`，绑定 `RootContext` XID，通过 `SeataXidClientInterceptor` 透传 `TX_XID`，调用真实 `HttpLeaveQuotaTransferClient` 并断言不抛异常。

### CI 在现有桩安装之后追加两批消费者测试

- 新增一步运行 `-pl iboot-ai,iboot-monitor,iboot-file,iboot-job test -Dtest='PermissionScopeContractTest'`；
- 现有 workflow 消费者步骤改为同时运行 `HttpLeaveQuotaContractTest` 与 `HttpLeaveQuotaTransferContractTest`；
- 提供者步骤的测试过滤扩大到包含新生成的划转测试类（生成后确认实际类名，必要时用 `Leave_quota*Test` 通配）。

保持现有的 `contract` profile 隔离与预热顺序不变。

## Risks / Trade-offs

- [移除 `Accept-Version` 匹配后，提供者测试不再覆盖版本头路径] → 版本头行为仍由 `AuthControllerScopeTest` 与网关消费者测试覆盖；提供者测试改为验证内部消费者真实的无版本头请求。
- [四个模块各自启动一个 WireMock，增加 CI 时间] → 四个测试都很轻量，且与现有单元测试同一 JVM 启动；必要时合并为一个 Maven 调用并行度由 Maven 默认控制。
- [划转契约只覆盖成功路径，失败映射可能漂移] → 既有 `HttpLeaveQuotaTransferClientTest` 已覆盖 400/409/503；提供者侧错误分支由控制器单元测试覆盖。
- [新增 surefire 配置可能覆盖模块原有配置] → 只在现有 `<configuration>` 中追加 `systemPropertyVariables`，不改动其他参数。

## Migration Plan

纯测试与 CI 变更，不改变生产接口或数据。合并后回滚只需还原相关测试、契约与 POM；无数据迁移。
