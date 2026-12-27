# Tasks

## 1. 会话键工具与客户端类型配置

- [x] 1.1 在 `iboot-kernel` 新增 `SessionKeys`（`onlineTokenKey(userId, clientType)`、`legacyOnlineTokenKey(userId)`、`onlineTokenPrefix(userId)`、客户端类型清洗规则）与 `Constants.CLIENT_TYPE`，补充中文 Javadoc；新增 `SessionKeysTest` 覆盖新键、旧键、前缀与非法类型回退 `other`，运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel test -Dtest=SessionKeysTest` 通过
- [x] 1.2 扩展 `AuthServerProperties` 的 `clientTypes` 映射（默认 `iboot-portal=web`、`iboot-cli=cli`、`iboot-miniapp=miniapp`，可在 `application.yml` 覆盖）并提供 `clientTypeOf(clientId)` 解析；补充单元测试覆盖默认映射、未知客户端回退清洗后的 clientId 与非法字符归一为 `other`
- [x] 1.3 更新 `iboot-auth` 的 `application.yml` 说明与 `AuthServerProperties` Javadoc（移除 CLI 过渡期注释），确保默认配置不破坏既有测试

## 2. 认证会话写入、驱逐与清理

- [x] 2.1 更新 `PortalTokenCustomizer`：解析客户端类型；交互式客户端统一写入 `clientType` 与会话记录并写 `online_token:<userId>:<clientType>`；`authorization_code` 调 `evictPreviousSession(userId, clientType)`；`refresh_token` 不驱逐；服务令牌不写在线映射；更新 `PortalTokenCustomizerTest`（门户写入 `web` 键、CLI 写入 `cli` 键且不驱逐 `web`、同类型驱逐、刷新按类型、未知类型回退）
- [x] 2.2 更新 `CredentialAuthenticator.evictPreviousSession(userId, clientType)`：独占开启时只按同类型键驱逐，`web` 类型缺失新键时兼容旧键 `online_token:<userId>` 并同步清理；更新 `CredentialAuthenticatorTest`
- [x] 2.3 更新登出与撤销路径：`AuthApplicationService.logout`、`SessionAwareAuthorizationService.revokeSession` 按会话 `clientType` 清理对应映射并兼容旧键；`SessionRevocationLogoutHandler` 仅撤销 `web` 会话；补充/更新对应单元测试，运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel,iboot-auth test` 通过

## 3. 在线列表、计数、强退与门户界面

- [x] 3.1 更新 `OnlineUserApplicationService`：列表从会话记录读取 `clientType`（缺省 `web`）；`getOnlineUserCount` 按 `userId` 去重；`forceLogout(tokenId)` 只删除目标会话及其同类型在线映射（`web` 兼容旧键）；更新 `OnlineUserApplicationServiceTest` 覆盖多类型列表、去重计数、按会话强退不影响其他类型与旧键兼容，运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-monitor test` 通过
- [x] 3.2 扩展 `OnlineUserResponse` 与 `OnlineUserExportVO` 增加 `clientType` 字段/导出列（调整后续列 order），补齐 Javadoc；更新相关 DTO/导出测试并确认导出列顺序稳定
- [x] 3.3 更新 `iboot-portal/src/views/monitor/OnlineUserView.vue` 增加客户端类型列，更新 `locales/zh-CN|en-US/monitor/online-user.json` 增加 `clientType` 与 `web`/`cli`/`miniapp` 文案；运行门户构建或类型检查（`iboot-portal` 使用 `cnpm run build`）通过

## 4. 回归与本地验收

- [x] 4.1 扩展或新增自动化回归覆盖：同一用户门户与 CLI 同时登录互不驱逐；在线列表返回 `web`/`cli` 两条记录且按用户计数为 1；强退 CLI 会话后 CLI 令牌被拒绝而门户仍可用；CLI 登出不影响门户；PAT 不进入在线列表且不被强退影响；在本地全栈环境（或对应的集成测试）执行并记录结果，同时确认 `scripts/regress/cli.sh` 相关断言通过
- [x] 4.2 运行受影响模块测试 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel,iboot-auth,iboot-monitor,iboot-cli test` 与 `mvn -s /home/lam/repo/settings.xml -DskipTests install` 均通过

## 5. 文档与收尾

- [x] 5.1 更新 `docs/zh|en/23-微服务底座操作指南.md`、`docs/zh|en/25-开发者 CLI 操作指南.md` 与 `docs/zh|en/26-CI 与个人访问令牌.md`（如涉及在线名单/CLI 过渡期限制/强退说明），移除 CLI 不参与在线名单的过渡期描述，补充客户端类型、按用户去重计数与强退范围说明
- [x] 5.2 更新 `ROADMAP.md`：S4 状态改为已完成/本地验收，Security Native 成熟度移除「多客户端会话未开始」，§6.2.1 CLI 过渡期限制说明同步更新，最近更新日期更新
- [x] 5.3 运行 `bash scripts/check-docs-i18n.sh`（必要时 `--update-hashes`）通过；运行 `openspec validate add-multi-client-sessions --strict` 通过；确认 `git diff` 不包含临时产物或真实凭据

## Workflow follow-up

- 按项目评审要求完成后归档本变更。
- 归档后核对 `openspec/specs/auth-service/spec.md` 与 `openspec/specs/developer-cli/spec.md` 的修改/新增/移除需求已同步，且 `ROADMAP.md` 与文档链接有效。
