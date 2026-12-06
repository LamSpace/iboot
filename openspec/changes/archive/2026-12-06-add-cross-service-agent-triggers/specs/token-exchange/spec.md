# Spec Delta

## MODIFIED Requirements

### Requirement: 主体令牌必须有效

`subject_token` MUST 是认证服务签发且当前有效的访问令牌，包括门户会话令牌与个人访问令牌。系统 MUST 校验签名、令牌类型、来源会话或 PAT 的撤销记录以及主体身份；签名非法、已过期、已撤销或找不到来源会话的令牌 MUST 被拒绝，且 MUST NOT 签发派生令牌。派生令牌 MAY 作为 `subject_token` 用于链式交换；系统 MUST 校验其签名、来源会话或 PAT 的撤销记录与 `act` 调用方，但 MUST NOT 要求其受众包含授权服务器。

#### Scenario: 门户会话令牌有效

- **WHEN** 调用方提交未登出、未过期的门户会话令牌
- **THEN** 交换成功，派生令牌的用户与部门保持不变

#### Scenario: 个人访问令牌有效

- **WHEN** 调用方提交未撤销、未过期的个人访问令牌
- **THEN** 交换成功，派生令牌的权限不超过该 PAT 的有效权限

#### Scenario: 已撤销的主体令牌

- **WHEN** 用户已登出、被强制下线，或 PAT 已被撤销
- **THEN** 交换被拒绝并返回 `invalid_grant`
- **AND** 不签发派生令牌

#### Scenario: 签名非法或已过期

- **WHEN** 主体令牌签名非法、不是认证服务签发，或已超过自身有效期
- **THEN** 交换被拒绝
- **AND** 错误响应不得泄露令牌内容

#### Scenario: 派生令牌可作为主体

- **WHEN** `iboot-ai` 以 `iboot-workflow` 先前交换得到的、受众为 `iboot-ai` 的派生令牌作为主体，请求面向 `iboot-workflow` 的受众
- **THEN** 交换成功，最终令牌仍绑定原用户会话
- **AND** 最终令牌只包含本次请求的 scope

#### Scenario: 非受信任调用方不能链式交换

- **WHEN** 未登记为可链式交换的调用方尝试使用带 `act` 的派生令牌作为主体
- **THEN** 交换被拒绝
- **AND** 不签发派生令牌

### Requirement: 派生令牌收窄

派生令牌 MUST 携带 `aud`（请求的受众）、`act`（调用方身份）、收窄后的权限集合与短有效期。`permissions` MUST 等于主体有效权限与请求 `scope`（权限码集合）的交集；未请求 scope 时 `permissions` MUST 为空。请求包含主体不具备或未知的权限码时 MUST 被拒绝并返回 `invalid_scope`。派生令牌有效期 MUST 不超过配置的交换有效期；PAT 主体 MUST NOT 超过 PAT 剩余有效期；门户主体由共享会话控制，会话过期后即使令牌自身 `exp` 未到 MUST 失效。用户 ID、用户名与部门 MUST 保持不变。链式交换时，`act` MUST 保留既有调用链，新调用方作为最外层 `act`，原调用方保留在嵌套 `act` 中。

#### Scenario: 权限取交集

- **WHEN** 主体拥有 `user:list` 与 `job:list`，交换只请求 `user:list`
- **THEN** 派生令牌只包含 `user:list`
- **AND** 下游据此执行时不能获得 `job:list` 的权限

#### Scenario: 未请求 scope

- **WHEN** 交换请求不带 `scope` 参数
- **THEN** 派生令牌不携带任何功能权限
- **AND** 仍可用于只要求登录态的接口

#### Scenario: 越界 scope

- **WHEN** 请求的 scope 包含主体不具备的权限码
- **THEN** 交换被拒绝并返回 `invalid_scope`
- **AND** 不签发部分授权的令牌

#### Scenario: 有效期不超过主体剩余时间

- **WHEN** 主体令牌只剩 2 分钟有效期，而交换配置的有效期为 5 分钟
- **THEN** 派生令牌的有效期不超过 2 分钟

#### Scenario: 链式交换保留 act 链

- **WHEN** `iboot-workflow` 先把用户令牌换为 `aud=iboot-ai`，`iboot-ai` 再换为 `aud=iboot-workflow`
- **THEN** 最终令牌的 `act` 以 `iboot-ai` 为最外层调用方
- **AND** 嵌套 `act` 保留 `iboot-workflow`

### Requirement: 原始令牌不转发与失败关闭

调用方服务 MUST 只使用派生令牌访问下游，MUST NOT 把用户的原始访问令牌转发给任何下游服务或外部系统。交换失败时，调用 MUST 失败关闭；MUST NOT 回退到原始令牌、匿名调用、服务账号或系统账号。链式交换 MUST 继续使用派生令牌作为主体，MUST NOT 借链式交换回退到原始令牌。

#### Scenario: 下游只收到派生令牌

- **WHEN** 服务代表用户调用下游
- **THEN** 下游收到的 Authorization 令牌是认证服务签发的派生令牌
- **AND** 请求与日志中不出现用户的原始访问令牌

#### Scenario: 认证服务不可用

- **WHEN** 认证服务不可达、超时或返回错误
- **THEN** 调用失败并返回可辨识的下游不可用语义
- **AND** 不以原始令牌或匿名方式继续调用

#### Scenario: 交换被拒

- **WHEN** 交换因主体无效、受众或 scope 越界被拒绝
- **THEN** 调用失败关闭
- **AND** 调用方不自行签发或缓存其他令牌替代

#### Scenario: 链式交换仍不转发原始令牌

- **WHEN** `iboot-ai` 在收到派生令牌后需要调用 `iboot-workflow`
- **THEN** 它使用派生令牌继续交换
- **AND** 用户原始令牌不会到达 `iboot-workflow`

### Requirement: 交换可审计且不泄露令牌

每次交换 MUST 记录调用方、主体用户、目标受众、请求 scope、结果与失败原因，且 MUST NOT 记录主体令牌、派生令牌或客户端密钥。审计记录 MUST 进入现有日志与审计入口，可按调用方与结果检索。链式交换的审计 MUST 记录完整的 `act` 调用链与链深度。

#### Scenario: 成功交换可追溯

- **WHEN** 一次交换成功
- **THEN** 审计记录包含调用方、用户、受众与授予的 scope
- **AND** 记录可用于回答「谁代表谁访问了什么」

#### Scenario: 失败交换可追溯

- **WHEN** 一次交换因主体无效或越界被拒绝
- **THEN** 审计记录包含调用方、目标受众与失败原因
- **AND** 不包含令牌原文或密钥

#### Scenario: 日志不含令牌

- **WHEN** 检索交换相关日志
- **THEN** 日志中不出现 `subject_token`、派生令牌或客户端密钥的完整值

#### Scenario: 链式交换可追溯

- **WHEN** 一次交换使用派生令牌作为主体
- **THEN** 审计记录包含完整 `act` 调用链与链深度
- **AND** 不包含任何令牌原文
