# ai-agent-tools Specification

## Purpose

为智能体提供跨服务的受控工具契约：业务服务以集群内端点暴露既有能力，提供方校验用户身份与权限，AI 只负责工具白名单与写操作确认，工具端点不进入公网入口。

## Requirements

### Requirement: 内部工具端点与外部不可达

业务服务 SHALL 只在 `/internal/agent-tools/**` 暴露 Agent 工具端点。端点 MUST NOT 匹配网关的任何外部路由，MUST NOT 通过共享密钥白名单绕过 JWT，MUST NOT 出现在公开接口文档中。

#### Scenario: 网关不路由内部工具端点

- **WHEN** 外部客户端经网关请求 `/internal/agent-tools/approval/todo`
- **THEN** 网关返回 404
- **AND** 请求不到达任何业务服务

#### Scenario: 内部端点仍要求登录态

- **WHEN** 请求缺少 Authorization 头直接访问内部工具端点
- **THEN** 提供方返回 401
- **AND** 不执行任何业务操作

#### Scenario: 共享密钥不能替代用户令牌

- **WHEN** 请求只携带 `X-Internal-Token` 而不携带 JWT
- **THEN** 提供方返回 401
- **AND** 端点不因共享密钥而放行

### Requirement: 提供方校验用户身份与权限

提供方 MUST 校验认证服务签发的 JWT（含受众），并 MUST 执行显式方法级授权，权限强度不得低于对应公开接口。调用者身份 MUST 只来自令牌，MUST NOT 接受请求头、查询参数或请求体中的用户标识。

#### Scenario: 以派生令牌中的用户身份执行

- **WHEN** `iboot-ai` 携带用户 A 的派生令牌调用内部工具端点
- **THEN** 操作归属用户 A
- **AND** 返回数据受用户 A 的数据范围约束

#### Scenario: 权限不足被本地拒绝

- **WHEN** 用户缺少工具对应的权限码（例如 `approval:approve`）
- **THEN** 提供方返回 403
- **AND** 不执行业务操作

#### Scenario: 请求体中的身份字段被忽略

- **WHEN** 请求体包含 `userId`，而令牌中的用户是用户 B
- **THEN** 提供方按用户 B 执行或拒绝请求
- **AND** 不使用请求体中的用户标识

#### Scenario: 受众不符被拒绝

- **WHEN** 派生令牌的受众不包含当前服务
- **THEN** 提供方返回 401
- **AND** 不执行业务操作

### Requirement: 调用方收敛为 iboot-ai

启用服务间授权时，`/internal/agent-tools/**` MUST 只允许证书身份 `iboot-ai` 调用。其他服务、门户与无证书请求 MUST 在业务执行前被拒绝。

#### Scenario: 仅 AI 可以调用

- **WHEN** 携带 `iboot-ai` 客户端证书的请求访问内部工具端点
- **THEN** 服务间授权通过
- **AND** 请求进入 JWT 与权限校验

#### Scenario: 其他服务被拒绝

- **WHEN** `iboot-workflow`、`iboot-gateway` 或 `iboot-portal` 的证书访问同一端点
- **THEN** 返回 403
- **AND** 不执行业务操作

#### Scenario: 无客户端证书被拒绝

- **WHEN** 请求没有客户端证书
- **THEN** 返回 403
- **AND** 不执行业务操作

### Requirement: 读写分级与确认复用

只读工具 MUST 只调用只读操作。写工具 MUST 由 AI 生成待确认动作，MUST NOT 在模型发起调用的同一轮执行；确认后 MUST 按记录的原始参数执行一次。提供方端点 MUST 独立校验权限，不得依赖 AI 的确认状态。

#### Scenario: 只读工具无副作用

- **WHEN** 智能体调用审批待办或任务日志工具
- **THEN** 下游只执行读取
- **AND** 业务数据不发生变更

#### Scenario: 写工具先停后确认

- **WHEN** 模型调用批准请假或立即执行任务工具
- **THEN** AI 返回待确认动作
- **AND** 不向提供方发起写请求

#### Scenario: 确认后执行一次

- **WHEN** 运行发起人确认未过期的待确认动作
- **THEN** 提供方按原始参数执行一次
- **AND** 重复确认不再执行

#### Scenario: 绕过确认仍受下游权限约束

- **WHEN** 调用方试图跳过确认直接调用内部写端点
- **THEN** 提供方仍按令牌权限校验
- **AND** 权限不足时返回 403，不执行业务操作

### Requirement: 审计与敏感数据

AI 侧 MUST 在运行轨迹中记录工具名、参数摘要、结果摘要与确认决策；提供方 MUST 按既有操作审计记录调用用户与操作。两端 MUST NOT 记录完整令牌、密码或密钥原值。

#### Scenario: AI 运行轨迹可追溯

- **WHEN** 任一跨服务工具执行完成
- **THEN** 运行轨迹包含工具名、参数摘要与结果摘要
- **AND** 可按运行标识回查

#### Scenario: 提供方保留操作记录

- **WHEN** 内部写端点成功执行
- **THEN** 提供方按既有审计记录用户、操作与结果
- **AND** 可从审计反查该次操作

#### Scenario: 敏感值不落审计

- **WHEN** 工具结果包含令牌、密码或密钥类字段
- **THEN** 两端只保留摘要或不保留该字段
- **AND** 原值不进入审计与模型上下文

### Requirement: 故障隔离与不回退

下游不可用、超时或返回 401/403 时，AI MUST 将工具结果映射为可辨识的失败。AI MUST NOT 回退到公开 `/api/**` 或其他路径；单个工具失败 MUST NOT 影响其他工具或普通对话。

#### Scenario: 下游不可用

- **WHEN** 内部工具端点超时或不可达
- **THEN** 工具返回可辨识的失败结果
- **AND** 不静默返回空回答

#### Scenario: 不回退公开接口

- **WHEN** 内部工具端点返回 404
- **THEN** 工具失败
- **AND** 不改为调用公开 `/api/**` 接口

#### Scenario: 其他工具不受影响

- **WHEN** 一个跨服务工具失败
- **THEN** 其他工具与普通对话继续可用
- **AND** 故障不扩散到整个智能体服务
