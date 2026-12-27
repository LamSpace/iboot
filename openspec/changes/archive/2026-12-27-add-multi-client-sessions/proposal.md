# Proposal

## Why

当前在线会话映射只有 `online_token:<userId>` 一个键，独占会话逻辑会按用户清除旧会话：门户登录会覆盖或驱逐 CLI 会话，CLI 登录则为了不误伤门户被排除在在线名单之外。随着后续微信小程序接入（S3），同一用户会同时持有门户、CLI 与小程序会话，单一在线映射既无法隔离不同客户端类型，也让管理员看不到、无法强退 CLI 会话。需要把在线会话键升级为按用户与客户端类型隔离的模型，移除 CLI 过渡期例外，并为将来的小程序会话预留客户端类型。

## What Changes

- 在线会话映射键由 `online_token:<userId>` 改为 `online_token:<userId>:<clientType>`；共享会话记录增加 `clientType` 字段。客户端类型由 OAuth 注册客户端映射（默认 `iboot-portal → web`、`iboot-cli → cli`，预留 `miniapp`，未知客户端回退为客户端标识），并支持配置扩展。
- 独占会话驱逐只在同一 `clientType` 内发生：门户登录不驱逐 CLI 会话，CLI 登录不驱逐门户会话；同一类型重复登录仍按独占配置驱逐旧会话。刷新令牌只更新自身类型映射。
- 移除 CLI 过渡期例外：CLI 授权码登录写入 `online_token:<userId>:cli`，出现在在线列表并显示 `cli` 客户端类型，管理员可按会话强制下线 CLI 会话；CLI 登出只清理自己的会话。
- 在线列表响应与导出增加 `clientType` 字段，门户「在线用户」页面增加客户端类型列与中英文文案；在线用户总数按 `userId` 去重（同一用户多类型会话计为 1 个在线用户）。
- 兼容滚动升级期间的旧会话：缺少 `clientType` 的会话按 `web` 处理，旧键 `online_token:<userId>` 作为 `web` 兼容读取并在驱逐/登出/强退时清理；新写入只使用新键。
- 管理员强制下线按会话删除目标会话及其对应类型的在线映射，不影响同一用户的其他客户端类型会话，也不影响 PAT（PAT 仍不出现在在线列表、不被会话级强退撤销）。
- 更新认证、CLI 与运维相关双语文档（`docs/zh|en/23`、`25`、`26` 等涉及的过渡期限制说明）与 `ROADMAP.md`。
- 不实现微信小程序登录端点与绑定流程（S3）、不改变 PAT 语义与撤销入口、不新增用户级"一键强退所有类型"接口。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `auth-service`: 在线会话键按 `userId + clientType` 隔离；独占驱逐与刷新只作用于同类型；在线列表、导出与计数展示多客户端会话；强制下线按会话覆盖所有交互式客户端类型；移除 `iboot-cli` 过渡期例外；PAT 例外保持不变。
- `developer-cli`: 移除 CLI 授权码登录不写在线名单的过渡期限制；CLI 会话参与在线名单、显示 `cli` 类型，且不驱逐门户会话，支持被管理员强制下线。

## Impact

- 后端：`iboot-kernel`（常量/会话键工具）、`iboot-auth`（`PortalTokenCustomizer`、`CredentialAuthenticator`、`AuthApplicationService`、`SessionRevocationLogoutHandler`、`SessionAwareAuthorizationService`、`AuthServerProperties`）、`iboot-monitor`（`OnlineUserApplicationService`、`OnlineUserResponse`、`OnlineUserExportVO`）；不修改业务领域服务。
- 前端：`iboot-portal` 在线用户页面与 `locales/zh-CN|en-US/monitor/online-user.json` 增加客户端类型列与文案。
- 测试：`iboot-auth`、`iboot-monitor` 单元测试与 CLI/在线会话回归；本地需验证门户与 CLI 同时在线、互不驱逐、在线列表区分类型与按会话强退。
- 文档：`docs/zh|en/23-微服务底座操作指南.md`、`docs/zh|en/25-开发者 CLI 操作指南.md`、`docs/zh|en/26-CI 与个人访问令牌.md`（如涉及在线名单说明）、`ROADMAP.md`、`docs/en/i18n-lock.json`。
- 兼容与回滚：旧会话按 `web` 兼容读取；回滚到旧版本后单键在线映射只保留最新 `web` 会话，需要重新登录恢复。
