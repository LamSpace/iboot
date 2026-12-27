# Design

## Context

- 当前在线映射只有单键 `online_token:<userId>`：`PortalTokenCustomizer.writeSession()` 写入该键，`CredentialAuthenticator.evictPreviousSession(userId)` 按用户驱逐旧会话，`SessionRevocationLogoutHandler`、`AuthApplicationService`、`SessionAwareAuthorizationService` 与 `OnlineUserApplicationService` 均按单键读写。
- `PortalTokenCustomizer.customize()` 通过 `AuthServerProperties.getCliClientId()` 识别 CLI：CLI 授权码登录既不做独占驱逐，也不写在线映射（过渡期例外）；门户登录则驱逐所有旧会话并写在线映射。`AuthServerProperties` 绑定 `iboot.auth.server.*`，当前只有 `clientId`、`cliClientId`。
- 共享会话记录键为 `login_tokens:<sessionId>`，内容为 Map（userId、username、permissions、roles、loginIp、browser、os、loginTime、deptId、nickname），尚无 `clientType`。
- `OnlineUserApplicationService.getOnlineUsers()` 扫描 `login_tokens:*` 转换 `OnlineUserResponse`；`forceLogout(tokenId)` 按脱敏 tokenId 找到会话，删除会话键，并在在线映射指向该会话时删除映射；`getOnlineUserCount()` 直接返回会话键数量。`OnlineUserExportVO` 与门户 `OnlineUserView.vue` 展示用户、部门、IP、浏览器、OS、登录时间、角色。
- `JwtAuthenticationFilter` 校验自包含令牌只依赖 `login_tokens:<jti>` 与滑动续期，不直接依赖在线映射；PAT 走 `pat_tokens:<jti>` 独立命名空间，不写在线映射。
- 规范中的过渡期例外分布在 `auth-service`（在线会话对管理员可见可控）与 `developer-cli`（CLI 登录不干扰浏览器会话（过渡期）），并注明由 `add-multi-client-sessions` 落地后移除。

## Goals / Non-Goals

**Goals:**

- 在线映射按 `userId + clientType` 隔离，门户与 CLI（以及未来小程序）会话互不驱逐。
- CLI 会话参与在线名单、可被管理员按会话强退，CLI 登出不影响门户。
- 在线列表与导出展示客户端类型，在线用户数按用户去重。
- 滚动升级期间旧会话/旧键可兼容读取并在清理路径收敛。

**Non-Goals:**

- 不实现 S3 微信小程序登录端点、绑定流程与前端；本次仅预留 `miniapp` 客户端类型与映射能力。
- 不改变 PAT 语义：PAT 仍不写在线映射、不出现在在线列表、不被会话级强退撤销。
- 不增加“按用户一键强退所有客户端类型”的新接口；保留按会话 `tokenId` 强退。
- 不改变令牌自包含验签、滑动续期时长与 JWT 声明结构（`clientType` 只存共享会话与在线列表，不新增 JWT 声明）。

## Decisions

### D1：客户端类型解析与在线键格式

- 新增 `com.iboot.kernel.security.SessionKeys` 工具类，集中生成与匹配会话键：
  - `onlineTokenKey(userId, clientType)` → `online_token:<userId>:<clientType>`；
  - `legacyOnlineTokenKey(userId)` → `online_token:<userId>`；
  - `onlineTokenPrefix(userId)` → `online_token:<userId>:`（用于扫描）；
  - `clientType` 校验为非空且仅含 `[A-Za-z0-9_-]`，最长 32，否则归一为 `other`。
- `AuthServerProperties` 增加 `Map<String, String> clientTypes`，默认 `iboot-portal → web`、`iboot-cli → cli`，预留 `iboot-miniapp → miniapp`；可通过 `application.yml` 覆盖/追加。`PortalTokenCustomizer` 依据注册客户端 `clientId` 解析 `clientType`：命中映射取映射值，未命中回退为清洗后的 `clientId`。
- 共享会话记录增加 `Constants.CLIENT_TYPE = "clientType"` 字段；不修改 JWT 声明。旧会话缺少该字段时统一按 `web` 处理。

### D2：会话写入、驱逐、刷新与清理

- `PortalTokenCustomizer.customize()`：
  - 解析 `clientType`；对交互式客户端（`authorization_code`、`refresh_token`）统一写共享会话并写 `online_token:<userId>:<clientType>`，移除 CLI 不写在线映射的例外；`client_credentials` 服务令牌分支不变。
  - `authorization_code` 新登录统一调用 `credentialAuthenticator.evictPreviousSession(userId, clientType)`，只驱逐同类型旧会话；`refresh_token` 不驱逐，只更新当前类型映射。
- `CredentialAuthenticator.evictPreviousSession(userId, clientType)`：独占配置开启时读取 `onlineTokenKey(userId, clientType)`；若 `clientType=web` 且新键不存在，再兼容读取旧键 `legacyOnlineTokenKey(userId)`；删除对应 `login_tokens:<sessionId>` 与在线映射（`web` 同时清理匹配的旧键），日志记录客户端类型。
- `AuthApplicationService.logout(token)`：按会话记录读取 userId 与 clientType（缺失按 `web`），仅删除该会话对应的在线映射（新键；`web` 兼容旧键）与会话键；清理 `LoginMetrics` 在线数仅针对匹配映射。
- `SessionAwareAuthorizationService.revokeSession(authorization)`：读取会话记录获取 `clientType`（缺失按 `web`），仅删除匹配的在线映射后删除会话键；找不到会话时按 `web` 兼容清理旧键。
- `SessionRevocationLogoutHandler`（认证服务登录页表单登出）：只撤销 `web` 类型在线映射指向的会话，不影响 CLI/小程序会话。
- 新写入只写新键，不镜像旧键；旧键只在读取兼容与清理路径处理。滚动升级期间旧副本可能无法看到新键，属于短暂窗口，全部副本升级后一致。

### D3：在线列表、计数、强退与界面

- `OnlineUserApplicationService`：
  - `getOnlineUsers` 从会话记录读取 `clientType`（缺失按 `web`），填充 `OnlineUserResponse.clientType`；仍按登录时间倒序。
  - `getOnlineUserCount` 扫描 `login_tokens:*` 读取会话 `userId` 并去重计数，同一用户多客户端会话计为 1。
  - `forceLogout(tokenId)` 定位目标会话后读取 userId 与 clientType，删除目标会话及匹配的在线映射（`web` 兼容旧键），不影响其他类型会话与其他用户。
- `OnlineUserResponse` 增加 `clientType` 字段（含 Javadoc/Schema 与 builder）；`OnlineUserExportVO` 增加“客户端类型”列（插在用户名之后，后续列 order 顺延）。
- `iboot-portal/src/views/monitor/OnlineUserView.vue` 增加客户端类型列（值显示为 `web`/`cli`/`miniapp`/其他原值或文案映射），`locales/zh-CN|en-US/monitor/online-user.json` 增加 `clientType` 列名与类型文案。
- CLI `iboot online list/kick` 无需改协议：CLI 会话出现在列表后，现有 `kick` 即可强退 `cli` 类型会话；`scripts/regress/cli.sh` 中断言 PAT 不改变在线数量仍成立（按用户去重与 PAT 不写映射均满足）。

### D4：测试与验收

- `iboot-kernel`：新增 `SessionKeysTest` 覆盖键格式、旧键、客户端类型清洗。
- `iboot-auth`：更新 `PortalTokenCustomizerTest`（门户/CLI 分别写 `web`/`cli` 键；CLI 登录不驱逐门户；同类型登录驱逐；刷新按类型写映射；服务令牌不写在线映射；未知客户端类型回退）与 `CredentialAuthenticatorTest`（按类型驱逐、旧键兼容）；补充 `AuthApplicationServiceTest` 登出按类型清理，新增/更新 `SessionRevocationLogoutHandler` 与 `SessionAwareAuthorizationService` 测试。
- `iboot-monitor`：更新 `OnlineUserApplicationServiceTest` 覆盖列表 `clientType`、缺省 `web`、按用户去重计数、强退只删目标类型映射与旧键兼容；补充导出 VO 字段断言。
- 回归/集成：验证门户登录与 CLI 登录同时在线互不驱逐；在线列表含 `web`/`cli` 两条记录且计数为 1；强退 CLI 会话后 CLI 令牌 401、门户仍 200；CLI 登出后门户仍 200；PAT 不进入列表、不被强退影响。

## Risks / Trade-offs

- **滚动升级混合版本**：旧副本只认 `online_token:<userId>` 旧键 → 新写入只写新键，混合部署窗口内独占驱逐与强退可能短暂不完整；升级完成即一致，文档记录窗口行为，回滚需用户重新登录。
- **旧键残留**：历史 `online_token:<userId>` 会随 TTL 过期；登出、驱逐、强退路径按 `web` 兼容清理；不影响会话有效性（验签只依赖 `login_tokens`）。
- **客户端类型扩展**：未知注册客户端回退为 clientId；S3 注册小程序客户端时通过配置映射 `iboot-miniapp → miniapp`，无需改代码。
- **在线人数语义变化**：从“会话数”改为“按 userId 去重”；现有单会话场景结果不变，多客户端场景更符合「在线用户」含义；更新相关测试与文档说明。
- **前端与导出列顺序**：新增列会改变导出列 order；更新导出测试与门户构建，避免列错位。

## Migration Plan

1. `iboot-kernel` 增加会话键工具与 `clientType` 常量，`AuthServerProperties` 增加客户端类型映射。
2. `iboot-auth` 改写入/驱逐/刷新/登出/撤销路径并保留旧键兼容清理，补充单元测试。
3. `iboot-monitor` 更新在线列表/计数/强退/导出，`iboot-portal` 增加客户端类型列与双语文案。
4. 执行模块测试与本地门户 + CLI 在线会话验收；更新文档、ROADMAP 与双语锁文件。
5. 回滚：回退本变更并重新登录；旧版本只认旧键，`web` 会话可恢复，CLI 会话退回过渡期例外。
