# Design

## Context

- 版本基线：`spring-cloud.version = 2025.1.0`（根 `pom.xml`），其 `spring-cloud-dependencies` BOM 托管 `spring-cloud-contract.version = 5.0.0`；项目运行在 Boot 4.0.3 / Java 25。spike 发现 5.0.0 的 `convert` 目标在 Maven 3.9.16 下因 `nonFilteredFileExtensions` 为空而失败，且其默认 RestAssured 5.5.6 与 Spring Framework 7 不兼容，因此项目显式使用 **SCC 5.0.3 + RestAssured 7.0.0**。SCC 5.0.3 的 verifier 内置 YAML 契约转换（`YamlContractConverter`），stub-runner 内置 `StubRunnerReactiveDiscoveryClient` 与 LoadBalancer 自动配置，可用于网关的 `lb://` 路由。
- 现状：仓库内没有任何 Pact 或 Spring Cloud Contract 依赖。workflow 的跨服务 HTTP 客户端只有 `HttpLeaveQuotaClient`（`/internal/leave/quota/deduct`、`/internal/leave/quota`，带 `X-Internal-Token` 与 `TX_XID`）；`workflow → notify` 走 outbox + RocketMQ，不是 HTTP。gateway 是纯代理，无出站 HTTP 客户端，路由定义在 `application-local.yml` / `application-nacos.yml`。
- 既有回归：`api-contract-regression` 负责提供者 OpenAPI 快照、路由覆盖、冒烟与权限矩阵，均在运行时执行；`workflow` 现有 `HttpLeaveQuotaClientTest` 用 `MockRestServiceServer` 手写响应。
- CI：`regress.yml` 的 PR 任务先 `mvn -DskipTests install`，再按模块跑网关与 CLI 测试；全栈任务在定时/手动触发。

## Goals / Non-Goals

**Goals:**

- 用 SCC 5.0.0 建立两条关键服务边的消费者驱动契约，提供者构建期验证，消费者用契约桩测试真实代码。
- CI 在 PR 阶段执行契约门禁，本地一条命令复现。
- 修正 ROADMAP 对 `workflow → notify` 的错误描述，并同步双语文档。

**Non-Goals:**

- 不覆盖消息契约（outbox 事件 JSON）；`workflow → notify` 的 RocketMQ 事件不在本变更内。
- 不替代、不修改 `api-contract-regression` 的全量快照、路由覆盖、冒烟与权限矩阵。
- 不引入 Pact、Pact Broker 或跨仓库契约治理；消费者均为本仓 Java/Spring 服务。
- 不为 portal（TypeScript）生成契约。

## Decisions

### 1. 选用 Spring Cloud Contract 5.0.3，而非 Pact

- `spring-cloud-dependencies:2025.1.0` 已托管 SCC 5.0.0（与 Boot 4.0.x 同属一个 release train），但 5.0.0 在 Maven 3.9.16 上的 `convert` 目标不可用；5.0.3 是同一 5.0 线的修复版，插件与 verifier 版本一致。
- 插件可从契约生成提供者验证测试，「破坏性变更使提供者构建失败」直接由构建保证，无需手写验证测试。
- stub-runner 与 Spring Cloud LoadBalancer 集成，gateway 的 `lb://iboot-auth`、`lb://iboot-system` 可在测试中解析到契约桩实例；Pact mock server 需要手工改路由 URI。
- Pact 的优势（多语言消费者、Broker 跨仓治理）在本单仓、全 Java 消费者的场景下用不上。

### 2. 契约放在提供者模块，使用 YAML DSL

- `iboot-system/src/test/resources/contracts/leave-quota/`：`deduct.yml`、`query.yml`；断言 `X-Internal-Token`、`TX_XID` 请求头、请求体字段、200 状态与 `Result<LeaveQuotaResponse>` 的 `totalCount/usedCount/frozenCount/remainingCount`。
- `iboot-system/src/test/resources/contracts/auth/scope.yml`：`GET /api/auth/scope`，断言 CloudEvents 信封下的 `userId/username/dataScope/...`。
- `iboot-auth/src/test/resources/contracts/auth/logout.yml`：`POST /api/auth/logout`，断言 200 与统一响应结构。
- 选择 YAML：verifier 5.0.0 原生支持，不向仓库引入 Groovy 源码；复杂匹配不足以覆盖的部分留在现有单元测试。

### 3. 提供者验证使用 `@WebMvcTest` 基类，不启动外部依赖

- `iboot-system` 配置两个基类并按契约包映射：`LeaveQuotaContractBase`（`InternalLeaveQuotaController` + mock `LeaveQuotaApplicationService`，属性 `iboot.leave-quota.internal-token=test-internal-token`、`seata.enabled=true`）与 `ScopeContractBase`（`AuthController` + mock `AuthApplicationService`，复用 `AuthControllerScopeTest` 的安全与 `ApiVersionConfig` 配置）。
- `iboot-auth` 用 `LogoutContractBase`（`AuthController` + mock `AuthApplicationService`），必要时导入 `ApiVersionConfig`。
- 生成测试只验证 HTTP 契约（路径、头、状态、JSON 结构），业务逻辑仍由现有测试覆盖。

### 4. 消费者测试使用 stub-runner，调用真实客户端/路由

- workflow：新增 `HttpLeaveQuotaContractTest`，用 JUnit 5 `StubRunnerExtension` 以 `LOCAL` 模式启动 `iboot-system` 桩，`@StubRunnerPort` 取端口，构造带 `SeataXidClientInterceptor` 的 `RestClient` 和真实 `HttpLeaveQuotaClient`；绑定 `RootContext` 后调用 `deduct`，断言快照字段。保留现有 `HttpLeaveQuotaClientTest` 覆盖 400/503 等非契约分支。
- gateway：新增 `GatewayContractTest`，`@SpringBootTest(RANDOM_PORT)` + `@AutoConfigureStubRunner(ids = "com.iboot:iboot-auth:+:stubs,com.iboot:iboot-system:+:stubs", stubsMode = LOCAL)`，沿用现有测试的 Nacos/Sentinel/SSL 关闭配置；测试属性把 `IBOOT_AUTH_URI`、`IBOOT_SYSTEM_URI` 设为 `lb://iboot-auth`、`lb://iboot-system`，由 stub-runner 的 reactive discovery 注册实例；断言 `/api/auth/logout` 与 `/api/auth/scope` 的路由与响应信封。

### 5. 构建与 CI 编排

- 根 `pom.xml`：新增 `spring-cloud-contract.version=5.0.3` 属性与 `spring-cloud-contract-maven-plugin` 的 `pluginManagement`；同时把 `io.rest-assured` 的 6 个构件显式提升到 `7.0.0`，覆盖 SCC BOM 的 5.5.6。
- 提供者模块显式绑定 `convert`（process-test-resources）、`generateTests`（generate-test-sources）与 `generateStubs`（package）三个 execution，**不使用 `extensions=true`**：扩展加载会把插件的 Maven Resolver 依赖装入 Maven 核心，在 CI 的 Maven 版本上触发 `BasicAuthCache` classloader 冲突；显式绑定同样会把 `stubs` 构件安装到本地仓库。
- 在根 `pluginManagement` 中为 SCC 插件排除 `maven-shared-incremental:1.1` 传递的 `maven-core`/`maven-plugin-api`（Maven 2.2.1）：旧版核心依赖会再次把冲突的 httpclient/wagon 装入插件 Realm；Maven 核心由运行时提供。
- CI 固定 **Maven 3.9.16**：runner 自带的 3.10.2 与插件 Realm 的 resolver/httpclient 冲突（`BasicAuthCache` 类型转换失败）；本地与插件自身均按 3.9.16 验证。
- 提供者模块加 `spring-cloud-starter-contract-verifier`（test）；消费者模块加 `spring-cloud-starter-contract-stub-runner`（test）。
- CI 在现有 `mvn -DskipTests install` 之后增加契约步骤：提供者必须 `clean test`（SCC 在“无需生成”的增量构建中不重新注册生成目录，会导致生成测试漏编译），消费者跑 `*ContractTest`；`install` 阶段已生成并安装 stubs，满足 `stubsMode=LOCAL`。
- 消费者模块的 Surefire 显式传入 `maven.repo.local=${settings.localRepository}`，避免 stub-runner 回退到 `~/.m2/repository`。
- 本地复现：`mvn -DskipTests install && mvn -pl iboot-system clean test -Dtest='Leave_quotaTest,AuthTest' && mvn -pl iboot-auth clean test -Dtest=AuthTest && mvn -pl iboot-workflow test -Dtest='*ContractTest' && mvn -pl iboot-gateway test -Dtest='*ContractTest'`。

### 6. 文档与路线图

- 新增双语文档 `docs/zh/29-消费者驱动契约测试.md` 与 `docs/en/29-consumer-driven-contract-testing.md`，写入 `docs/en/i18n-lock.json` 并更新两侧 README 索引。
- `ROADMAP.md`：把 M1 从「未完成路线」移入 Micro Service Native「已完成」，并更正服务边为 `workflow → system`、`gateway → auth/system`，注明 `workflow → notify` 为消息边、不在 CDCT 范围。
- 文档完成后运行 `python3 scripts/check_docs_i18n.py` 并刷新哈希。

## Risks / Trade-offs

- **SCC 5.0.0 在 Maven 3.9.16 上不可用** → 使用同一 5.0 线的 5.0.3；已在 spike 中验证生成、stub 与运行均通过。
- **RestAssured 5.5.6 与 Spring Framework 7 不兼容** → 根 POM 显式提升 `io.rest-assured` 构件到 7.0.0；生成的 MockMvc 测试 API 不变。
- **生成测试在增量构建中被漏编译** → 提供者契约测试统一使用 `clean test`；CI 与本地命令一致。
- **`extensions=true` 在 CI 触发 Maven 核心 classloader 冲突** → 改为显式绑定三个 goal；本地与 CI 均验证 `stubs` 构件正常安装。
- **YAML 契约表达能力** → 断言只覆盖消费者依赖的字段与状态；复杂错误分支留在现有单元测试。
- **stub 安装与 reactor 顺序** → CI 沿用两段式先 `install` 再跑测试；本地命令写进文档。
- **网关 reactive 服务发现集成** → 现有测试已关闭 Nacos；若 `lb://` 无法解析到桩，退路是在测试内用 `StubRunner` 端口覆盖路由 URI，但仍保持契约桩为唯一响应来源。
- **`@WebMvcTest` 与真实安全链差异** → scope 契约复用现有 `AuthControllerScopeTest` 的配置；logout 契约显式导入必要配置，避免把安全链差异误判为契约问题。
- **与 `api-contract-regression` 重叠** → 契约只断言消费者依赖字段；全量快照与运行时回归保持独立。
