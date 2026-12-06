# token-exchange Specification


## Purpose

让服务在代表用户调用下游时，只能持有一枚由认证服务签发、限定目标受众与权限、随来源会话撤销的派生令牌，而不是转发用户的原始访问令牌。

## Requirements

### Requirement: 标准令牌交换端点

系统 SHALL 在 `/oauth2/token` 接受 `grant_type=urn:ietf:params:oauth:grant-type:token-exchange`。调用方 MUST 以已登记的机密客户端身份完成客户端认证；未认证、未登记或客户端未被授权发起交换时 MUST 被拒绝。请求 MUST 提供 `subject_token`、`subject_token_type`、`audience` 与 `requested_token_type`；缺少或非法的参数 MUST 被拒绝。成功响应 MUST 包含 `access_token`、`issued_token_type`、`token_type`、`expires_in` 与 `scope`。

#### Scenario: 成功交换

- **WHEN** 已登记的调用方携带有效的用户访问令牌、目标受众与权限 scope 请求交换
- **THEN** 认证服务返回派生访问令牌与 `expires_in`
- **AND** 响应中的 `issued_token_type` 为重言类型 `urn:ietf:params:oauth:token-type:access_token`
- **AND** 响应中的 `scope` 等于实际授予的权限集合

#### Scenario: 拒绝未认证的调用方

- **WHEN** 请求没有客户端认证信息，或客户端凭据错误
- **THEN** 请求以客户端认证错误被拒绝
- **AND** 不校验主体令牌，也不签发任何令牌

#### Scenario: 拒绝未登记或未授权的客户端

- **WHEN** 已通过客户端认证的客户端未登记 token exchange 授权类型
- **THEN** 请求被拒绝并返回可辨识的 `unauthorized_client` 语义
- **AND** 不签发任何令牌

#### Scenario: 缺少目标受众

- **WHEN** 请求缺少 `audience` 参数
- **THEN** 请求被拒绝并返回 `invalid_request`
- **AND** 不签发任何令牌
### Requirement: 主体令牌必须有效

`subject_token` MUST 是认证服务签发且当前有效的访问令牌，包括门户会话令牌、个人访问令牌与服务令牌。系统 MUST 校验签名、令牌类型、来源会话或 PAT 的撤销记录以及主体身份；签名非法、已过期、已撤销或找不到来源会话的令牌 MUST 被拒绝，且 MUST NOT 签发派生令牌。服务令牌 MUST 额外校验 `typ=service`、客户端仍启用与自身短有效期，但不要求来源会话或 PAT 撤销记录。派生令牌 MAY 作为 `subject_token` 用于链式交换；系统 MUST 校验其签名、来源会话或 PAT 的撤销记录与 `act` 调用方，但对服务主体派生令牌 MUST 校验服务类型与短有效期，且 MUST NOT 要求其受众包含授权服务器。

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

#### Scenario: 服务令牌可作为主体

- **WHEN** `iboot-ai` 以 `iboot-job` 获取的、`typ=service` 且受众为 `iboot-ai` 的服务令牌作为主体
- **THEN** 交换成功，派生令牌保持服务主体
- **AND** 认证服务校验客户端仍启用与令牌短有效期

#### Scenario: 非受信任调用方不能链式交换

- **WHEN** 未登记为可链式交换的调用方尝试使用带 `act` 的派生令牌作为主体
- **THEN** 交换被拒绝
- **AND** 不签发派生令牌
### Requirement: 调用方与受众白名单

每个调用方客户端 MUST 配置允许请求的受众集合。请求的 `audience` 不在该客户端的允许集合内时 MUST 被拒绝并返回可辨识的 `invalid_target` 语义。系统 MUST NOT 依据调用方自报的身份或请求参数扩大允许范围。

#### Scenario: 请求白名单内的受众

- **WHEN** 调用方为自己被允许的下游服务请求派生令牌
- **THEN** 交换成功，派生令牌的 `aud` 等于该受众

#### Scenario: 请求白名单外的受众

- **WHEN** 调用方请求未被授权访问的受众
- **THEN** 交换被拒绝
- **AND** 不签发指向该受众的令牌
### Requirement: 派生令牌收窄

派生令牌 MUST 携带 `aud`（请求的受众）、`act`（调用方身份）、收窄后的权限集合与短有效期。`permissions` MUST 等于主体有效权限与请求 `scope`（权限码集合）的交集；未请求 scope 时 `permissions` MUST 为空。请求包含主体不具备或未知的权限码时 MUST 被拒绝并返回 `invalid_scope`。派生令牌有效期 MUST 不超过配置的交换有效期；PAT 主体 MUST NOT 超过 PAT 剩余有效期；门户主体由共享会话控制，会话过期后即使令牌自身 `exp` 未到 MUST 失效；服务主体 MUST NOT 超过原服务令牌的剩余有效期。用户 ID、用户名与部门 MUST 保持不变；服务主体 MUST 保持 `sub=service:<clientId>`、`typ=service` 与 `uid=0`，MUST NOT 获得用户昵称、部门或角色。链式交换时，`act` MUST 保留既有调用链，新调用方作为最外层 `act`，原调用方保留在嵌套 `act` 中。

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

#### Scenario: 服务主体派生令牌保持服务身份

- **WHEN** `iboot-ai` 以服务令牌换取向 `iboot-job` 的派生令牌
- **THEN** 派生令牌的 `sub` 仍为 `service:iboot-job` 且 `typ=service`
- **AND** 不出现用户昵称、部门或角色声明
### Requirement: 撤销随来源会话

派生令牌 MUST 复用主体令牌的 `jti` 与来源会话或 PAT 的撤销记录，MUST NOT 写入新的在线名单、改变在线列表或驱逐会话。主体会话登出、被强制下线或 PAT 被撤销后，派生令牌的下一次请求 MUST 失败。派生令牌的短有效期 MUST 独立生效，不能因来源会话仍然有效而延长。服务主体派生令牌 MUST NOT 依赖会话或 PAT 撤销记录，MUST 在服务客户端停用或自身短有效期结束时失效。

#### Scenario: 登出后派生令牌失效

- **WHEN** 用户登出，随后使用此前签发的派生令牌访问下游
- **THEN** 下游返回认证失败
- **AND** 不因为派生令牌仍在有效期内而放行

#### Scenario: PAT 撤销后派生令牌失效

- **WHEN** 用户撤销作为交换主体的 PAT，随后使用派生令牌访问下游
- **THEN** 下游返回认证失败

#### Scenario: 短有效期独立生效

- **WHEN** 派生令牌超过自身有效期，但来源会话仍未超时
- **THEN** 下游拒绝该派生令牌
- **AND** 来源会话本身不受影响

#### Scenario: 服务主体的撤销边界

- **WHEN** 服务客户端被停用或密钥被轮换
- **THEN** 新服务令牌无法获取
- **AND** 已签发服务令牌及其派生令牌在短有效期结束后失效
### Requirement: 原始令牌不转发与失败关闭

调用方服务 MUST 只使用派生令牌访问下游，MUST NOT 把用户的原始访问令牌转发给任何下游服务或外部系统。交换失败时，调用 MUST 失败关闭；MUST NOT 在用户交换失败时回退到原始令牌、匿名调用、服务账号或系统账号。服务主体 MUST 通过独立的 `client_credentials` 流程获取服务令牌，MUST NOT 把服务令牌作为用户交换失败后的回退。链式交换 MUST 继续使用派生令牌作为主体，MUST NOT 借链式交换回退到原始令牌。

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

#### Scenario: 服务主体只走独立流程

- **WHEN** 用户令牌交换失败，调用方转而尝试获取服务令牌
- **THEN** 服务令牌只能通过 `client_credentials` 流程获取
- **AND** 不得把服务令牌伪装成该用户的派生令牌
### Requirement: 交换可审计且不泄露令牌

每次交换 MUST 记录调用方、主体用户或服务主体标识、目标受众、请求 scope、结果与失败原因，且 MUST NOT 记录主体令牌、派生令牌或客户端密钥。审计记录 MUST 进入现有日志与审计入口，可按调用方与结果检索。链式交换的审计 MUST 记录完整的 `act` 调用链与链深度。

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

#### Scenario: 服务主体交换可追溯

- **WHEN** 一次交换使用服务令牌作为主体
- **THEN** 审计记录包含服务客户端标识、受众与授予的 scope
- **AND** 不包含用户身份或令牌原文
