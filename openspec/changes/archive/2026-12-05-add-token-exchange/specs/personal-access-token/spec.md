# Spec Delta

## ADDED Requirements

### Requirement: PAT 可作为令牌交换主体

个人访问令牌 SHALL 能作为令牌交换的 `subject_token`。派生令牌的有效权限 MUST 为 PAT 当前有效权限与交换请求 scope 的交集；有效期 MUST NOT 超过 PAT 的剩余有效期；用户、角色与部门快照 MUST 保持不变。PAT 撤销、过期或用户停用、删除后，派生令牌 MUST 在下一次请求失效。派生令牌 MUST NOT 扩大 PAT 的权限、延长其有效期，也 MUST NOT 用于签发、查看或撤销 PAT 的接口。

#### Scenario: 使用 PAT 交换

- **WHEN** 调用方以未撤销、未过期的 PAT 请求交换
- **THEN** 派生令牌以该 PAT 的用户身份签发
- **AND** 权限与有效期都不超过该 PAT

#### Scenario: 权限不扩大

- **WHEN** PAT 的 scope 只包含 `user:list`，交换请求 `user:list` 与 `job:list`
- **THEN** 交换被拒绝
- **AND** 不签发包含 `job:list` 的派生令牌

#### Scenario: PAT 撤销后派生令牌失效

- **WHEN** PAT 被撤销，随后使用由它换来的派生令牌访问下游
- **THEN** 下游返回认证失败
- **AND** 不需要等待派生令牌自身过期

#### Scenario: 有效期不超过 PAT

- **WHEN** PAT 只剩 1 天有效期，而交换配置的有效期为 5 分钟
- **THEN** 派生令牌有效期不超过 5 分钟，且不超过 PAT 的剩余有效期

#### Scenario: 派生令牌不能管理 PAT

- **WHEN** 使用由 PAT 换来的派生令牌调用 PAT 管理接口
- **THEN** 请求被拒绝
- **AND** 与原 PAT 的「PAT 不能管理 PAT」规则一致
