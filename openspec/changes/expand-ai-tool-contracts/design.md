# Design

## Context

参见 `proposal.md` 的 Why。现有 SCC 工具链与契约基类已在 `iboot-system`、`iboot-auth` 落地，消费者测试使用 `StubRunnerExtension` 从本地仓库加载桩。AI 的三个下游客户端路径不同：

- `AdminApiClient`：`/api/user/list`、`/api/log/login/list`，返回原始 JSON。
- `AdminOrgSnapshotClient`：`/api/dept/list`、`/api/menu/list`、`/api/role/list`、`/api/role/{id}`、`/api/user/list`，解析 CloudEvents 信封下的字段。
- `JobApiClient`：`/api/monitor/backup/summary`、`POST /api/monitor/backup/records`，返回原始 JSON。

系统、monitor 与 job 的响应都经过 CloudEvents 信封，契约需要断言 `data.code`、`data.data`（分页接口还有 `data.total`）。

## Goals / Non-Goals

**Goals:**

- 为 AI 工具调用的 system、monitor、job 接口补齐提供者契约与消费者测试。
- 修正登录日志的调用目标：从 system 改为 monitor。
- 让 CI 在合并请求阶段执行新增的提供者与消费者契约测试。

**Non-Goals:**

- 不覆盖 gateway 其余路由、auth 的 JWKS 边与 RocketMQ 消息契约。
- 不在契约测试里验证 `@PreAuthorize`；授权由控制器测试与既有权限矩阵覆盖。
- 不改变 SCC 插件 Realm、提供者测试 `clean` 与远程 stub 仓库策略。

## Decisions

### system 管理端契约复用 `SystemContractBase`，并在测试配置中关闭方法安全

把 `UserController`、`DeptController`、`MenuController`、`RoleController` 加入 `SystemContractBase` 的 `@WebMvcTest(controllers = ...)`，新增 `UserMapper`、`UserApplicationService`、`ConfigApplicationService`、`DeptApplicationService`、`PostApplicationService`、`RoleApplicationService`、`MenuApplicationService` 的 `@MockitoBean`，在 `@BeforeEach` 为列表/详情返回固定数据。

管理端端点带 `@PreAuthorize`，而 SCC 生成的测试没有认证信息。`SecurityTestConfig` 当前启用了 `@EnableMethodSecurity`，需要移除该注解，否则契约请求会得到 403。授权行为仍由各控制器单元测试与 `api-contract-regression` 的权限矩阵覆盖。

备选方案是用 SCC `baseClassMappings` 把 `contracts/admin/**` 映射到独立基类。不采用：当前只需要一个基类，映射配置的匹配行为需要额外验证，收益不足以抵消复杂度。

### monitor 与 job 各自新增契约基类和 `contract` profile

- `MonitorContractBase`：`@WebMvcTest(controllers = LogController.class)`，Mock `LoginLogApplicationService`、`OperateLogApplicationService`、`RunLogApplicationService`；`LoginLogApplicationService` 返回固定登录日志页。
- `JobContractBase`：`@WebMvcTest(controllers = BackupController.class)`，Mock `BackupApplicationService`、`RestoreDrillService`；为 summary 与触发备份返回固定结果。
- 两个模块的 POM 增加 `spring-cloud-starter-contract-verifier` 测试依赖与 `contract` profile；插件版本沿用父 POM 的 `${spring-cloud-contract.version}`。
- 两个基类都不启用 `@EnableMethodSecurity`，只提供 permit-all 的测试过滤链。

`iboot-monitor` 与 `iboot-job` 已在上一轮加入 surefire 的 `maven.repo.local`，本次复用。

### 契约断言 CloudEvents 信封与消费者实际解析的字段

- system：
  - `admin/user-list.yml`：`GET /api/user/list?pageNum=1&pageSize=200`，断言 `data.code`、`data.data` 行字段与 `data.total`。
  - `admin/dept-list.yml`、`admin/menu-list.yml`：断言 `data.data` 数组字段。
  - `admin/role-list.yml`：断言 `data.data` 行字段与 `data.total`。
  - `admin/role-detail.yml`：`GET /api/role/5`，断言 `data.data.menuIds` 与 `data.data.deptIds`。
- monitor：
  - `login-log/login-list.yml`：`GET /api/log/login/list`，断言分页信封与登录日志字段。
- job：
  - `backup/summary.yml`：`GET /api/monitor/backup/summary`。
  - `backup/trigger.yml`：`POST /api/monitor/backup/records`。

请求头统一包含 `Authorization: Bearer test-token` 与 `Accept-Version: 1`，与 AI 客户端实际发送一致；查询参数按消费者测试的调用固定。

### 登录日志改走 monitor：新增 `monitor-base-url` 与 `monitorRestClient`

- `AiProperties.Agent` 增加 `monitorBaseUrl`，默认 `http://iboot-monitor`；`application.yml` 增加 `monitor-base-url: ${IBOOT_AI_AGENT_MONITOR_BASE_URL:https://iboot-monitor}`。
- `AgentToolConfig` 增加 `monitorRestClient` Bean，基地址取上述属性。
- `AdminApiClient` 构造器改为接收 `adminRestClient` 与 `monitorRestClient` 两个客户端；`queryUsers` 使用 admin，`queryLoginLogs` 使用 monitor。类名保留，避免重命名工具装配；在类注释中说明登录日志属于 monitor。

备选方案是新增 `MonitorApiClient` 并改 `QueryLoginLogsTool` 的依赖。不采用：当前只有一个登录日志方法，多一个类与一处装配变更，收益不足。

### 消费者测试保持纯 JUnit，不启动 Spring 上下文

- `AdminApiContractTest`：同时下载 system 与 monitor 桩，构造真实的 `AdminApiClient`（两个 RestClient 分别指向两个桩），分别断言 `queryUsers` 与 `queryLoginLogs` 的返回 JSON。
- `AdminOrgSnapshotContractTest`：用 system 桩构造 `AdminOrgSnapshotClient`，断言部门层级、角色 `menuIds`/`deptIds`、用户 `roleIds`。
- `JobApiContractTest`：用 job 桩构造 `JobApiClient`，断言备份概览与触发备份返回契约信封。

三个测试都只使用 `RestClient.builder()` 与桩地址，不需要 Nacos、数据库或安全上下文。

### CI 安装四个桩并预热 monitor/job

- `-Pcontract -pl iboot-system,iboot-auth,iboot-monitor,iboot-job -DskipTests install`。
- 提供者测试：system 过滤加入 `AdminTest`；monitor 跑 `Login_logTest`；job 跑 `BackupTest`，均带 `clean`。
- 在 `-Pcontract` 之前用既有控制器测试预热 monitor/job 的 Surefire/JUnit 依赖，避免 fresh CI 的插件 Realm transport 冲突。
- AI 消费者测试：`mvn -B -pl iboot-ai test -Dtest='AdminApiContractTest,AdminOrgSnapshotContractTest,JobApiContractTest'`。

## Risks / Trade-offs

- [关闭 system 契约基类的方法安全，契约测试不再验证权限] → 授权由控制器测试与权限矩阵覆盖；在基类注释中写明契约测试只验证形状。
- [system 契约基类装配的控制器与 Mock 增多，测试启动变慢] → 仍不连接外部中间件；如果明显变慢，再评估拆基类与 `baseClassMappings`。
- [登录日志默认目标从 system 改为 monitor，依赖旧默认值的部署会改变行为] → 新默认值符合网关路由与提供者位置；保留 `IBOOT_AI_AGENT_MONITOR_BASE_URL` 覆盖；文档 10/22 同步说明。
- [契约查询参数与消费者调用漂移] → 消费者测试使用与契约一致的参数；调用变化时同一 PR 更新契约。
- [`@WebMvcTest` 可能不包含 CloudEvents 响应 advice] → 先用提供者测试验证 `data.code` 断言；若缺失，在测试基类显式导入 advice Bean。

## Migration Plan

无数据库或部署拓扑变化。AI 服务新增 `monitor-base-url` 配置并改变登录日志调用目标；回滚时还原客户端、配置、契约与测试即可。契约仅影响测试与构建。
