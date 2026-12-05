# Tasks

## 1. 认证服务：交换端点与客户端登记

- [x] 1.1 在 `AuthServerProperties` 增加 `token-exchange` 配置（交换有效期、客户端 → secret/允许受众），并在 `registeredClientRepository` 注册机密客户端（`CLIENT_SECRET_BASIC` + `TOKEN_EXCHANGE`）；secret 为空时不注册该客户端。验证：单元测试覆盖已配置/未配置两种注册结果，且日志与 `toString` 不出现 secret。
- [x] 1.2 实现主体令牌解析：复用 `JwtTokenVerifier` 验签，按 `pat` 声明分别校验 `login_token:<jti>` 与 `pat_tokens:<jti>`，计算门户/PAT 的有效权限。验证：单元测试覆盖门户令牌、PAT、已登出、PAT 已撤销、过期与签名非法。
- [x] 1.3 实现 `TokenExchangeAuthenticationProvider`：校验调用方受众白名单、scope 交集（越界整笔拒绝）、TTL 不超过主体剩余有效期；派生令牌复用主体 `jti`，写入 `aud`、`act`、`scope`、收窄后的 `permissions`，并在 additional parameters 返回 `issued_token_type`。验证：单元测试覆盖成功、`invalid_client`、`invalid_grant`、`invalid_target`、`invalid_scope` 与 TTL 上限。
- [x] 1.4 在 `authorizationServerFilterChain` 的 token endpoint 注册 SAS `OAuth2TokenExchangeAuthenticationConverter` 与自研 provider，确认既有授权码/刷新令牌/客户端认证不受影响。验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-auth test` 通过，既有 OIDC 契约测试不回归。
- [x] 1.5 增加交换审计与 Micrometer 计数器（调用方、受众、结果），日志不记录任何令牌或 secret。验证：测试断言成功/失败均有审计记录与指标，且日志不含令牌原文。

## 2. 内核：受众校验与交换客户端

- [x] 2.1 在 `JwtSecurityConfig` / `JwtTokenVerifier` 增加受众配置与校验：派生令牌（带 `act`）带 `aud` 时必须包含本服务标识；未带 `act` 的存量令牌不参与受众校验。验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-kernel test`，覆盖匹配、不匹配、存量令牌放行。
- [x] 2.2 在 `JwtAuthenticationFilter` 对带 `act` 的派生令牌校验自身 `exp`；普通自包含令牌与 PAT 的既有语义不变。验证：单元测试覆盖派生令牌过期、普通令牌忽略 `exp`、PAT 仍按 PAT 规则校验。
- [x] 2.3 新增 `TokenExchangeProperties`、`TokenExchangeAutoConfiguration` 与 `TokenExchangeClient`：按 Nacos 服务名访问 `iboot-auth`、走 `iboot` SSL bundle、使用 `client_secret_basic`；任何失败抛 `TokenExchangeException`，不回退原始令牌。验证：`MockRestServiceServer` 覆盖成功、4xx、5xx、超时与响应不可解析，均失败关闭。
- [x] 2.4 为 `iboot.security.audience` 与 `iboot.security.token-exchange.*` 补充配置说明与测试切片保护（默认关闭）。验证：默认配置下内核测试不发起网络调用，启用后创建客户端 Bean。

## 3. AI 服务调用点切换

- [x] 3.1 `iboot-ai` 配置交换客户端并改造 `AdminApiClient`：用户查询受众 `iboot-system`、scope `user:list`；登录日志受众 `iboot-monitor`、scope `loginlog:list`。验证：单元测试断言下游 Authorization 为派生令牌且不等于原始令牌；相关契约测试通过。
- [x] 3.2 改造 `JobApiClient`：受众 `iboot-job`、scope `backup:record:list`。验证：单元测试断言交换参数与下游令牌，契约测试通过。
- [x] 3.3 改造 AI 的 `PermissionScopeClient`（受众 `iboot-system`、scope 为空）与 `AdminOrgSnapshotClient`（受众 `iboot-system`，scope 覆盖 `user:list`、`dept:list`、`menu:list`、`role:list`、`role:query`）。验证：单元测试断言交换参数，组织快照同步回归通过。
- [x] 3.4 为 AI 增加失败关闭测试：认证服务不可达、受众/scope 被拒时下游调用不发生，响应为可辨识错误，且不出现原始令牌。验证：上述测试全部通过。

## 4. file / job / monitor 调用点切换

- [x] 4.1 改造 `iboot-file` 的 `PermissionScopeClient`（受众 `iboot-system`、scope 为空），验证：单元测试断言派生令牌与失败关闭行为，`mvn -s /home/lam/repo/settings.xml -pl iboot-file test` 通过。
- [x] 4.2 改造 `iboot-job` 的 `PermissionScopeClient`，验证方式同上，`mvn -s /home/lam/repo/settings.xml -pl iboot-job test` 通过。
- [x] 4.3 改造 `iboot-monitor` 的 `PermissionScopeClient`，验证方式同上，`mvn -s /home/lam/repo/settings.xml -pl iboot-monitor test` 通过。
- [x] 4.4 为三个服务补「原始令牌不转发」与「交换失败不回退」的回归，验证：测试断言下游请求令牌为派生令牌，认证服务不可用时调用失败而非匿名/原始令牌重试。

## 5. 配置、脚本与文档

- [x] 5.1 在 `.env.example` 增加各服务交换客户端 secret 占位，在 `scripts/dev-init.sh` 与 Docker 配置中按服务注入；缺省 secret 不注册客户端。验证：`scripts/dev-init.sh` 启动后认证服务日志显示四个客户端已登记（或明确提示未登记），且仓库无明文生产密钥。
- [x] 5.2 更新 `docs/zh/23`、`docs/zh/27` 与对应英文文档，说明交换端点、受众/scope 语义、失败关闭与配置方法；更新 `README.md` 与 `ROADMAP.md` 的 S1 状态。验证：`scripts/check-docs-i18n.sh` 通过。
- [x] 5.3 本地端到端验证：用门户登录令牌触发 AI 用户查询与一次数据权限查询，确认下游审计/日志出现 `act`、`aud` 与收窄后的 scope；用面向 `iboot-system` 的派生令牌直接访问 `iboot-file`，确认 401。验证：`scripts/regress/token-exchange.sh` 17/17 通过，认证日志记录 `caller=iboot-ai/iboot-file`、受众与 scope。

## 6. 集成回归

- [x] 6.1 运行相关模块测试：`mvn -s /home/lam/repo/settings.xml -pl iboot-auth,iboot-kernel,iboot-ai,iboot-file,iboot-job,iboot-monitor test`，验证全部通过。AI 集成测试需 `IBOOT_TLS_CERT_DIR` 指向绝对证书目录；job 备份集成测试需测试用 `MYSQL_SSL_PARAMS`，均为本地环境前置。
- [x] 6.2 运行相关契约与回归：AI/管理端与数据权限契约、`scripts/regress/permission-matrix.sh`、`scripts/regress/cli.sh`、`scripts/regress/token-exchange.sh`，验证无破坏性变更。验证：契约测试通过；权限矩阵 34/34、CLI/PAT 38/38、令牌交换 17/17。
- [x] 6.3 回归公开链路：门户 OIDC 登录、PAT/CLI、AI 工具调用、文件与任务数据权限；确认存量无 `act` 令牌仍可用，派生令牌跨受众被拒。验证：CLI 回归覆盖 OIDC/PAT/文件/任务数据权限；令牌交换回归覆盖跨受众拒绝与真实 file/ai 数据权限链；存量门户令牌（`aud=iboot-portal`）保持可用。

## Workflow follow-up

- 按项目评审要求归档变更，并把 ROADMAP S1 移入已完成。
