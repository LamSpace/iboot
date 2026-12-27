# Spec Delta

## ADDED Requirements

### Requirement: 多客户端会话键与独立驱逐

共享存储中的在线会话映射 SHALL 按用户与客户端类型隔离，使不同客户端类型的会话互不驱逐。

- 在线映射键 MUST 使用 `online_token:<userId>:<clientType>`，会话记录 MUST 包含 `clientType`。
- 客户端类型由注册客户端映射确定（默认 `iboot-portal → web`、`iboot-cli → cli`，预留 `miniapp`，未知客户端回退为客户端标识）。
- 独占会话驱逐 MUST 只删除同一 `clientType` 的旧会话；不同客户端类型 MUST 互不驱逐。
- 刷新令牌 MUST 只更新当前客户端类型的会话与在线映射，MUST NOT 覆盖其他类型。
- 缺少 `clientType` 的旧会话 MUST 按 `web` 兼容读取；旧键 `online_token:<userId>` MUST 在驱逐、登出或强退时一并清理。

#### Scenario: 门户与 CLI 独立登录

- **WHEN** 用户已登录门户，再通过 `iboot-cli` 完成授权码登录
- **THEN** 门户会话不被删除且继续可用
- **AND** 在线映射同时存在 `online_token:<userId>:web` 与 `online_token:<userId>:cli`

#### Scenario: 同类型重复登录驱逐旧会话

- **WHEN** 在独占会话开启时用户再次登录同一种客户端类型
- **THEN** 该类型的旧会话与旧在线映射被删除
- **AND** 其他客户端类型的会话保持有效

#### Scenario: 旧会话兼容读取

- **WHEN** 共享存储中存在缺少 `clientType` 与旧在线键的历史会话
- **THEN** 该会话按 `web` 类型处理并继续有效
- **AND** 后续驱逐、登出或强退可清理旧键

### Requirement: 多客户端在线会话对管理员可见可控

管理员 SHALL 能查看包含客户端类型的在线会话并对指定会话强制下线，覆盖全部交互式客户端类型。

- 在线列表 MUST 反映当前有效会话，每条记录 MUST 包含 `clientType`（`web`、`cli`、`miniapp` 或客户端标识）。
- 管理员按会话强制下线 MUST 立即生效于该会话的全部令牌，MUST 覆盖所有交互式客户端类型，MUST NOT 影响同一用户其他类型的会话。
- 在线用户总数 MUST 按 `userId` 去重。
- **PAT 例外**：个人访问令牌 MUST NOT 出现在在线列表，也 MUST NOT 被会话级强制下线覆盖；其撤销 MUST 通过 PAT 管理接口完成，用户停用或删除时同步失效。

#### Scenario: 在线列表可见

- **WHEN** 管理员打开在线用户页面
- **THEN** 能看到当前在线会话及其登录时间、IP、浏览器与客户端类型

#### Scenario: 强制下线

- **WHEN** 管理员对某在线会话执行强制下线
- **THEN** 该会话在列表中的记录消失且后续请求被拒绝
- **AND** 同一用户其他客户端类型的会话保持可用

#### Scenario: CLI 会话参与在线名单

- **WHEN** 用户通过 `iboot-cli` 完成授权码登录
- **THEN** 该会话出现在在线列表且客户端类型为 `cli`
- **AND** 管理员对该会话强制下线后 CLI 令牌被拒绝、门户会话不受影响

#### Scenario: 同一用户多类型会话计数

- **WHEN** 同一用户同时存在门户与 CLI 两个在线会话
- **THEN** 在线列表返回两条不同客户端类型的记录
- **AND** 在线用户总数按用户去重计为 1

#### Scenario: PAT 不参与在线名单

- **WHEN** 管理员打开在线用户页面
- **THEN** 列表不包含 PAT 会话
- **AND** 会话级强制下线不影响 PAT
- **AND** PAT 只能通过令牌管理接口或用户停用、删除撤销

## REMOVED Requirements

### Requirement: 在线会话对管理员可见可控

**Reason**: 原需求包含 `iboot-cli` 不参与在线名单的过渡期例外；`add-multi-client-sessions` 引入客户端类型与会话键隔离后，由「多客户端在线会话对管理员可见可控」替代。

**Migration**: 使用「在线会话对管理员可见可控」；在线列表、计数与强退语义按新需求执行，PAT 例外保持不变。
