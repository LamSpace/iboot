# Tasks

## 1. 认证服务登记服务客户端

- [x] 1.1 在 `AuthServerProperties` 增加服务客户端配置（clientId、allowed scopes、audience、TTL），并在 `application.yml` 增加环境变量映射；验证配置绑定测试覆盖缺省值、越界值与环境变量覆盖。

- [x] 1.2 在 `AuthorizationServerConfig.registeredClientRepository` 为 `iboot-job` 增加 `CLIENT_CREDENTIALS` 授权类型与允许的 scope；验证 `AuthorizationServerConfig` 测试能查询到该客户端，且未登记客户端仍只有原有授权类型。

- [x] 1.3 为服务客户端密钥缺失、客户端停用、越界 scope/受众补充单元测试；验证 `iboot-auth` 模块对应测试通过。

- [x] 1.4 在 `docs/zh/10-后端配置详解.md` 与 `docs/en/10-backend-configuration.md` 登记服务客户端配置、默认 TTL 与撤销边界；验证双语文档检查通过。

## 2. 服务令牌声明与签发

- [x] 2.1 在 `PortalTokenCustomizer` 增加 `CLIENT_CREDENTIALS` 分支，写入 `sub=service:<clientId>`、`typ=service`、`client_id`、`uid=0`、`permissions` 与 `aud`，跳过用户会话写入；验证 `PortalTokenCustomizer` 单元测试断言全部声明。

- [x] 2.2 补充服务令牌不写 `login_tokens`、`online_token`、`pat_tokens` 的测试；验证 Redis 模板无对应写入。

- [x] 2.3 补充服务令牌短有效期与无 refresh token 的测试；验证超过 TTL 后令牌不可用。

- [x] 2.4 在 `docs/zh/10-后端配置详解.md` 与 `docs/en/10-backend-configuration.md` 说明服务令牌声明与生命周期；验证双语文档检查通过。

## 3. 内核识别服务主体

- [x] 3.1 在 `Constants` 增加服务主体声明常量，并在 `JwtTokenVerifier` / `JwtAuthenticationFilter` 识别 `typ=service`；验证服务令牌跳过会话/PAT 查找但仍校验签名、`aud` 与 `exp`。

- [x] 3.2 在认证上下文 principal 中写入 `principalType=service`、`principalId=<clientId>`、`uid=0` 与 `permissions`；验证 `SecurityUtils.isServicePrincipal()` 与 `getCurrentUserId()=0`。

- [x] 3.3 在过滤器或授权规则中拒绝服务令牌访问 `/api/**`；验证服务令牌访问用户接口返回 401，用户令牌行为不变。

- [x] 3.4 补充 `JwtAuthenticationFilterTest`、`JwtTokenVerifierTest`、`SecurityUtils` 相关测试；验证 `iboot-kernel` 模块测试通过。

## 4. 令牌交换支持服务主体

- [x] 4.1 在 `TokenExchangeSubjectResolver` 增加服务令牌分支：校验 `typ=service`、`client_id`、`exp`，跳过会话/PAT 查找，使用令牌 `permissions` 作为有效权限；验证服务令牌主体解析测试。

- [x] 4.2 在 `TokenExchangeAuthenticationProvider` 中保留服务主体声明、按 scope 收窄、设置 `act` 链，且不生成用户昵称/部门/角色；验证派生令牌声明测试。

- [x] 4.3 限制服务主体派生令牌有效期不超过原服务令牌剩余时间；验证过期服务令牌交换被拒绝。

- [x] 4.4 补充“用户交换失败不得回退到服务令牌”“服务令牌不得触发审批事件”的测试；验证 `iboot-auth` 相关测试通过。

- [x] 4.5 在 `docs/zh/10-后端配置详解.md` 与 `docs/en/10-backend-configuration.md` 登记服务主体链式交换说明；验证双语文档检查通过。

## 5. 内核 ServiceTokenClient

- [x] 5.1 在 `iboot-kernel` 增加 `ServiceTokenClient` 与 `RestServiceTokenClient`，复用 `TokenExchangeProperties` 的客户端配置，提供 `client_credentials` 请求；验证单元测试覆盖成功、超时、非 200、缺少 token 字段。

- [x] 5.2 在 `TokenExchangeAutoConfiguration` 条件注册 `ServiceTokenClient`，不覆盖宿主自定义 Bean；验证自动配置测试。

- [x] 5.3 补充失败关闭测试：认证服务不可用、客户端密钥缺失、响应无 `access_token` 时抛出明确异常，不回退到用户令牌或匿名调用。

- [x] 5.4 在 `docs/zh/10-后端配置详解.md` 与 `docs/en/10-backend-configuration.md` 说明 `ServiceTokenClient` 的使用边界；验证双语文档检查通过。

## 6. 跨服务安全与集成回归

- [x] 6.1 增加服务令牌访问用户接口、错误受众、过期令牌、停用客户端、越权 scope 的矩阵测试；验证全部返回预期错误且不进入业务逻辑。

- [x] 6.2 增加“服务令牌 → 链式交换 → 内部工具端点”的集成测试，验证下游只收到派生服务令牌、`act` 链完整、无用户声明。

- [x] 6.3 运行 `iboot-auth`、`iboot-kernel`、`iboot-job` 及相关模块测试；验证无失败、无新增跳过。

- [x] 6.4 运行 `openspec validate add-service-principal-identity --strict`；验证通过。

- [x] 6.5 运行双语文档检查；验证通过。

## Workflow follow-up

- 归档变更提案并在归档前确认 `service-principal` 主规格已同步。
- 新建功能分支提交、开 PR 合并到 master。
