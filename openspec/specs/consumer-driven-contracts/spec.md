# consumer-driven-contracts Specification

## Purpose

让跨服务调用在提供者构建阶段就暴露破坏性变化：契约表达消费者真正依赖的请求与响应，提供者验证契约，消费者用同一份契约生成的桩测试真实客户端。

## Requirements

### Requirement: 关键服务边必须有消费者驱动的契约

系统 SHALL 为消费者实际调用的跨服务接口维护契约，并纳入版本管理。

- 每条契约 MUST 标明消费者、提供者、HTTP 方法与路径、必需请求头、请求体、响应状态与响应结构。
- 契约 MUST 只断言消费者实际依赖的字段；提供者新增不影响消费者的字段不得导致契约失败。
- 首批契约 MUST 覆盖 `workflow → system` 的请假额度扣减与查询，以及 `gateway → auth/system` 的认证路由与数据权限范围查询。

#### Scenario: 契约随提供者代码一同评审

- **WHEN** 提供者修改一个已被消费者依赖的接口
- **THEN** 契约文件的差异与该接口的实现差异出现在同一次评审中

#### Scenario: 消费者只依赖部分字段

- **WHEN** 提供者在响应中新增一个消费者未使用的字段
- **THEN** 既有契约仍然通过，不产生失败

### Requirement: 提供者在构建期验证契约

提供者构建 SHALL 从契约生成并执行验证用例；契约不满足时构建 MUST 失败。

- 验证 MUST 覆盖状态码、必需响应头、响应体的字段名、字段类型与嵌套结构。
- 验证 MUST 在无需外部中间件（注册中心、数据库、消息队列）的条件下执行。
- 失败输出 MUST 指出提供者、契约名称与不满足的字段或状态码。

#### Scenario: 提供者删除消费者依赖的字段

- **WHEN** 提供者从响应中移除一个被契约断言的字段
- **THEN** 提供者构建失败，并指出该契约与缺失字段

#### Scenario: 提供者修改状态码

- **WHEN** 提供者把一个契约声明的成功状态码改为其它值
- **THEN** 提供者构建失败，并指出期望状态码与实际状态码

#### Scenario: 提供者新增可选字段

- **WHEN** 提供者仅在响应中增加一个未被契约声明的字段
- **THEN** 提供者构建通过

### Requirement: 消费者使用契约桩验证真实调用

消费者测试 SHALL 使用由提供者契约生成的桩，调用真实的客户端或路由代码，而不是手写响应。

- 消费者测试 MUST 通过真实客户端代码发起请求，并断言客户端对响应的解析结果。
- 消费者 MUST NOT 在测试中复制一份手工维护的响应体作为契约来源。
- 契约桩 MUST 能在不启动真实提供者进程的条件下提供响应。

#### Scenario: 消费者解析提供者响应

- **WHEN** 消费者用契约桩执行一次额度扣减
- **THEN** 真实客户端把契约响应解析为额度快照，且字段值与契约一致

#### Scenario: 消费者依赖的内部头被保留

- **WHEN** 消费者调用契约覆盖的内部接口
- **THEN** 请求携带契约声明的内部令牌与全局事务标识头

#### Scenario: 网关把请求路由到契约提供者

- **WHEN** 网关测试用契约桩替代 auth 与 system 服务
- **THEN** 认证路径与数据权限范围路径分别到达对应提供者的桩，并保持响应信封

### Requirement: 契约成为持续集成门禁

契约的生成、提供者验证与消费者测试 SHALL 在持续集成的合并请求阶段自动执行。

- 任一契约失败 MUST 使合并请求检查失败，不得以告警方式放行。
- 开发者 MUST 能用与持续集成相同的命令在本地复现结果。
- 失败输出 MUST 足以定位到服务边、契约与失败断言。

#### Scenario: 破坏性变更阻断合并

- **WHEN** 合并请求中的提供者变更违反契约
- **THEN** 持续集成检查失败，合并被阻断

#### Scenario: 本地复现一致

- **WHEN** 开发者在本地执行契约检查命令
- **THEN** 得到的通过与失败结果与持续集成一致

### Requirement: 与全量契约回归保持边界

消费者驱动契约 MUST 与既有 `api-contract-regression` 的提供者快照、路由覆盖、冒烟与权限矩阵并行存在，不得相互替代。

- 消费者驱动契约 MUST 只断言消费者依赖的字段，不承担全量接口结构快照的职责。
- 既有的运行时回归 MUST 保持独立执行，不因本能力而删除或降级。

#### Scenario: 全量快照仍独立执行

- **WHEN** 契约测试通过但接口出现消费者未依赖的结构变化
- **THEN** 全量快照检查仍按自身规则报告该变化

#### Scenario: 契约失败不掩盖运行时回归

- **WHEN** 契约测试失败
- **THEN** 既有运行时回归仍按其既有流程执行并报告自身结果

### Requirement: 共享提供者接口的消费者必须用同一份契约桩验证

系统 SHALL 为被多个消费者调用的提供者接口维护一份共享契约，并让每个已知消费者用该契约生成的桩调用真实客户端。

- 共享契约 MUST 断言所有消费者实际解析的字段并集；任一字段被提供者删除或改类型时，提供者构建 MUST 失败。
- 每个消费者 MUST 有独立的消费者测试，断言自己的客户端对桩响应的解析结果。
- 消费者测试 MUST 复用提供者发布的同一份桩，不得为每个消费者复制手工响应体。

#### Scenario: 四个服务解析数据权限范围

- **WHEN** ai、monitor、file、job 分别用 `iboot-system` 的 scope 契约桩调用各自的 `PermissionScopeClient`
- **THEN** 四个客户端各自解析出自己依赖的字段，且这些字段都在契约中被断言

#### Scenario: 提供者删除共享字段

- **WHEN** 提供者从 scope 响应中移除 `superAdmin` 或 `visibleDeptIds`
- **THEN** 提供者构建失败，指出对应契约与缺失字段

#### Scenario: 内部调用不发送版本头

- **WHEN** 内部消费者按现有方式调用 scope 接口且不发送 `Accept-Version`
- **THEN** 契约桩仍匹配，消费者测试通过

### Requirement: 事务性内部接口必须有契约

系统 SHALL 为跨服务的 TCC Try 内部接口维护契约，覆盖成功响应的状态码与响应体结构。

- 提供者验证 MUST 覆盖 Try 的成功状态与响应信封。
- 消费者测试 MUST 绑定全局事务标识并通过真实客户端发起调用。
- 失败分支（鉴权失败、缺少全局事务、额度不足）由既有单元测试覆盖，不纳入契约要求。

#### Scenario: 审批服务发起额度划转 Try

- **WHEN** workflow 在全局事务中通过 `HttpLeaveQuotaTransferClient` 调用 system 的划转 Try 桩
- **THEN** 客户端接受响应，且桩返回的 `transferId` 与 `status=TRYING` 可被解析

#### Scenario: 提供者改变 Try 响应结构

- **WHEN** 提供者移除 Try 响应中的 `status` 或改变成功状态码
- **THEN** 提供者构建失败，指出对应契约与不满足的字段或状态码

### Requirement: AI 工具调用的下游接口必须有契约

系统 SHALL 为 AI 智能体工具调用的 system、monitor、job 管理端接口维护消费者驱动契约。

- system 管理端 MUST 覆盖用户列表、部门列表、菜单列表、角色列表与角色详情；角色详情契约 MUST 断言 `menuIds` 与 `deptIds`。
- monitor MUST 覆盖登录日志列表；job MUST 覆盖备份概览与触发备份。
- AI 消费者测试 MUST 用对应提供者的桩调用真实客户端，并断言客户端解析出的字段。
- 提供者删除或改名消费者依赖的字段时，提供者构建 MUST 失败。

#### Scenario: 知识图谱同步解析组织快照

- **WHEN** AI 用 system 契约桩拉取部门、菜单、角色与用户数据
- **THEN** `AdminOrgSnapshotClient` 解析出部门层级、角色 `menuIds`/`deptIds` 与用户 `roleIds`

#### Scenario: 备份工具调用 job 契约

- **WHEN** AI 用 job 契约桩调用备份概览与触发备份
- **THEN** 客户端返回契约声明的响应信封，不抛异常

#### Scenario: 提供者删除组织字段

- **WHEN** 提供者从角色详情中移除 `menuIds` 或从用户列表移除 `roleIds`
- **THEN** 提供者构建失败，指出对应契约与缺失字段

### Requirement: 消费者调用目标必须与提供者服务一致

跨服务消费者 SHALL 调用契约声明的提供者服务；目标服务与契约不一致时，契约测试 MUST 失败。

- 登录日志 MUST 由 monitor 提供；AI 客户端 MUST 使用 monitor 基地址发起调用。
- 网关对同一路径的路由 MUST 指向同一提供者服务。

#### Scenario: 登录日志寻址一致

- **WHEN** AI 查询登录日志
- **THEN** 请求到达 monitor 的登录日志契约桩，而不是 system

#### Scenario: 目标服务与契约不一致

- **WHEN** 消费者把登录日志发往 system，而契约由 monitor 发布
- **THEN** 消费者契约测试失败，指出目标服务与契约提供者不一致

### Requirement: JWKS 端点必须有消费者驱动契约

系统 SHALL 为 auth 的 `/oauth2/jwks` 维护契约，覆盖资源服务器验签所依赖的 JWK 字段。

- 契约 MUST 断言 `keys` 数组以及 `kty`、`kid`、`use`、`alg`、`n`、`e`。
- 提供者测试 MUST 在固定测试签名密钥下验证真实端点，不依赖数据库、Redis 或完整 OAuth2 授权流程。
- 消费者测试 MUST 用 `JwkSetProvider` 从契约桩解析公钥，并断言 `kid` 命中。
- 契约 MUST NOT 断言可选字段（如 `x5c`）或密钥轮换后的额外密钥。

#### Scenario: 资源服务器解析 JWKS

- **WHEN** 资源服务器用 auth 的 JWKS 契约桩构造 `JwkSetProvider`
- **THEN** `resolve("test-kid")` 返回非空公钥，且缓存大小为 1

#### Scenario: 提供者删除必需 JWK 字段

- **WHEN** 提供者从 JWKS 响应中移除 `kid`、`n` 或 `e`
- **THEN** 提供者构建失败，指出对应契约与缺失字段

#### Scenario: 新增额外密钥不破坏契约

- **WHEN** 提供者在 `keys` 中新增一把未被消费者依赖的密钥
- **THEN** 既有契约仍然通过

### Requirement: PAT 管理接口必须有消费者驱动契约

系统 SHALL 为 auth 的个人访问令牌接口维护契约，覆盖 CLI 实际调用的签发、列表与撤销。

- 契约 MUST 断言 CloudEvents + `Result` 信封，以及 CLI 读取的 `id`、`name`、`scopes`、`token`、`status` 字段。
- 提供者测试 MUST 在交互式会话的安全上下文中执行，不依赖 PAT 本身。
- 消费者测试 MUST 用 auth 桩构造真实 `GatewayClient`，并断言 `ApiResponse` 的解析结果。
- 使用 PAT 管理 PAT 被拒绝属于授权分支，由控制器测试覆盖，不纳入契约。

#### Scenario: CLI 签发个人访问令牌

- **WHEN** CLI 用 auth 桩向 `/api/auth/tokens` 发送签发请求
- **THEN** `ApiResponse` 成功，且 `data.token` 与契约一致

#### Scenario: CLI 列出个人访问令牌

- **WHEN** CLI 用 auth 桩查询 `/api/auth/tokens`
- **THEN** `ApiResponse` 成功，列表项包含契约中的 `name` 与 `status`

#### Scenario: CLI 撤销个人访问令牌

- **WHEN** CLI 用 auth 桩删除 `/api/auth/tokens/42`
- **THEN** `ApiResponse` 成功，且消息为撤销成功

#### Scenario: 提供者删除 CLI 依赖的字段

- **WHEN** 提供者从签发响应中移除 `token`，或从列表响应中移除 `status`
- **THEN** 提供者构建失败，指出对应契约与缺失字段
