# Spec Delta

## ADDED Requirements

### Requirement: CLI 会话参与在线名单且不驱逐门户会话

CLI 授权码登录 SHALL 写入 `cli` 类型的在线映射并出现在在线名单，同时不得驱逐门户会话。

- CLI 授权码登录 MUST 写入 `online_token:<userId>:cli` 与包含 `clientType=cli` 的共享会话，MUST NOT 驱逐 `web` 会话。
- CLI 会话 MUST 出现在在线列表，客户端类型为 `cli`，并 MUST 可被管理员按会话强制下线。
- CLI 登出 MUST 只清理自身会话及 `cli` 在线映射，MUST NOT 影响门户或其他类型会话。
- PAT 语义不变：PAT MUST NOT 写入在线映射或出现在在线列表。

#### Scenario: 门户会话保持

- **WHEN** 用户在门户已登录的情况下执行 `iboot login`
- **THEN** 门户的现有会话不被删除
- **AND** 门户下一次请求不因 CLI 登录而重新登录

#### Scenario: 在线列表显示 CLI 会话

- **WHEN** 管理员打开在线用户页面
- **THEN** 列表包含该用户的 CLI 会话且客户端类型为 `cli`
- **AND** 管理员强退该 CLI 会话后门户会话仍可用

#### Scenario: CLI 登出不影响门户

- **WHEN** 用户在 CLI 执行登出
- **THEN** CLI 会话与 `online_token:<userId>:cli` 被删除
- **AND** 门户会话与 `online_token:<userId>:web` 保持有效

## REMOVED Requirements

### Requirement: CLI 登录不干扰浏览器会话（过渡期）

**Reason**: `add-multi-client-sessions` 落地后，CLI 会话通过独立客户端类型在线映射参与在线名单，不再需要过渡期例外。

**Migration**: 使用新的「CLI 会话参与在线名单且不驱逐门户会话」要求；旧 CLI 会话升级后按 `cli` 类型处理或重新登录。
