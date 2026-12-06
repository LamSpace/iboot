# ai-agent-triggers Specification

## Purpose

让审批、任务等业务节点以声明式方式触发只读智能体：用户在场场景使用用户身份，定时任务失败分析使用服务主体身份；智能体选择、Prompt 与权限收口在 AI 服务，业务服务只上报事件与引用型数据。

## Requirements

### Requirement: 声明式触发定义

系统 SHALL 以配置声明「来源 + 事件 → 智能体 + Prompt 模板 + 所需权限 + 启停」。触发定义 MUST 只由 `iboot-ai` 维护；调用方 MUST 只上报事件、业务引用与变量，MUST NOT 指定智能体或提供完整 Prompt。未配置的事件 MUST 按无操作处理。

#### Scenario: 已配置事件触发对应智能体

- **WHEN** 审批服务上报 `APPROVAL_APPROVED`，且该事件已配置智能体与 Prompt 模板
- **THEN** AI 使用配置中的智能体启动运行
- **AND** 调用方上报的业务变量被渲染进固定模板

#### Scenario: 调用方不能指定智能体

- **WHEN** 触发请求试图携带 `agentId` 或完整 Prompt
- **THEN** AI 忽略这些字段或拒绝请求
- **AND** 实际运行的智能体仍来自服务端配置

#### Scenario: 未配置事件无操作

- **WHEN** 任务服务上报一个没有触发定义的事件
- **THEN** AI 返回无操作结果
- **AND** 不创建触发记录或运行

### Requirement: 用户委托身份

用户在场的触发运行 MUST 以业务操作人的用户身份执行：调用方 MUST 先把用户令牌交换为 `aud=iboot-ai` 的派生令牌，`iboot-ai` MUST 再为下游换取受众受限的派生令牌，MUST NOT 把用户原始令牌转发给任何下游。没有用户令牌的任务失败分析 MUST 使用 A4b-2a 的服务主体身份，MUST NOT 冒充用户。运行与触发记录 MUST 保存发起用户，或保存服务主体的类型与标识。

#### Scenario: 审批触发的身份

- **WHEN** 审批人通过申请并触发智能体
- **THEN** 运行记录中的发起用户是审批人
- **AND** 下游数据范围按审批人的权限执行

#### Scenario: 任务失败触发的身份

- **WHEN** 调度器在无用户请求时因任务失败触发智能体
- **THEN** 运行记录的主体类型为 `service`，主体标识为 `iboot-job`
- **AND** 不使用任何用户身份或用户令牌

#### Scenario: 原始令牌不转下游

- **WHEN** 触发运行调用业务服务的内部工具端点
- **THEN** 请求携带面向该服务的派生令牌
- **AND** 不携带用户原始访问令牌，服务触发也不携带新的用户令牌

#### Scenario: 会话撤销

- **WHEN** 用户在场触发后用户登出或会话被强制下线
- **THEN** 后续工具调用失败
- **AND** 运行以可辨识的失败结束，不产生部分写入
### Requirement: 只读约束

触发运行 MUST 只允许只读工具。目标智能体的工具白名单包含任何写工具时，`iboot-ai` MUST 在启动运行前拒绝触发；触发运行 MUST NOT 产生待确认动作或写副作用。

#### Scenario: 只读智能体可触发

- **WHEN** 目标智能体的工具白名单全部是只读工具
- **THEN** 触发运行正常启动
- **AND** 运行期间只执行读取

#### Scenario: 含写工具被拒绝

- **WHEN** 目标智能体的白名单包含批准请假或立即执行任务等写工具
- **THEN** 触发在启动运行前被拒绝
- **AND** 不产生待确认动作，也不发起下游写请求

#### Scenario: 模型尝试未授权写工具

- **WHEN** 模型请求调用不在白名单中的写工具
- **THEN** 工具不可见或被拒绝
- **AND** 下游不发生任何写操作

### Requirement: 异步、幂等与结果查询

`iboot-ai` MUST 在持久化触发记录后立即返回，运行 MUST 异步执行。同一 `eventId` MUST 只产生一次运行；重复或重试 MUST 返回已有记录。触发结果 MUST 可按来源、业务引用与运行标识查询。用户发起的记录 MUST 只对发起用户可见；服务主体发起且来源为 `job` 的记录 MUST 对持有 `job:log` 的用户可见，其他服务来源 MUST NOT 因此扩大可见范围。

#### Scenario: 异步返回

- **WHEN** 触发请求被接受
- **THEN** AI 立即返回触发标识与运行标识
- **AND** 不等待模型或工具执行完成

#### Scenario: 重复事件幂等

- **WHEN** 同一个 `eventId` 被再次提交
- **THEN** AI 返回已有的触发记录与运行标识
- **AND** 不新增运行

#### Scenario: 结果可查

- **WHEN** 触发运行结束
- **THEN** 可按触发标识查询状态、结果摘要与工具轨迹
- **AND** 普通用户只能查询自己发起的触发运行

#### Scenario: 用户结果按发起人隔离

- **WHEN** 普通用户查询触发结果
- **THEN** 只能看到自己发起的用户记录
- **AND** 看不到其他人的用户记录

#### Scenario: 任务分析结果对运维可见

- **WHEN** 持有 `job:log` 的用户按 `source=job` 与 `sourceRef=<jobId>` 查询
- **THEN** 可以看到 `iboot-job` 服务主体发起的任务分析记录
- **AND** 看不到其他来源或其他任务的服务记录
### Requirement: 失败隔离与业务不回滚

触发失败 MUST NOT 影响原业务事务。AI 不可用、令牌交换失败、配额不足或触发被拒绝时，业务操作 MUST 仍然成功；失败 MUST 记录为可辨识的触发状态与指标，MUST NOT 静默丢弃。

#### Scenario: AI 不可用

- **WHEN** 审批成功后 AI 服务不可达或超时
- **THEN** 审批仍返回成功
- **AND** 触发被记录为不可用并计入指标

#### Scenario: 配额不足

- **WHEN** 发起用户的智能体配额已耗尽
- **THEN** 触发运行以配额不足失败
- **AND** 原审批或任务操作不受影响

#### Scenario: 触发被拒绝

- **WHEN** 目标智能体含写工具或事件来源不匹配
- **THEN** 原业务操作仍然成功
- **AND** 触发记录为被拒绝或跳过

### Requirement: 防递归与 A4a 兼容

触发 MUST 只由公开业务入口发出；A4a 的 `/internal/agent-tools/**` 内部工具端点 MUST NOT 触发新的智能体运行。触发运行调用下游 MUST 继续使用既有内部工具端点及其权限校验，MUST NOT 新增共享密钥或绕过 JWT。

#### Scenario: 内部工具不触发

- **WHEN** 智能体通过内部工具端点批准请假
- **THEN** 不产生新的触发或嵌套运行
- **AND** 审批结果只产生一次

#### Scenario: 下游权限仍校验

- **WHEN** 触发运行调用审批详情等内部工具端点
- **THEN** 提供方仍按发起用户的权限校验
- **AND** 权限不足时返回 403

#### Scenario: 无共享密钥

- **WHEN** 触发运行调用内部工具端点
- **THEN** 使用令牌交换得到的派生 JWT
- **AND** 不使用共享密钥白名单

### Requirement: 审计与敏感数据

触发记录 MUST 记录来源、事件、业务引用、发起用户或服务主体类型与标识、智能体、运行标识、状态与结果摘要。两端 MUST NOT 记录完整令牌、密码或密钥；Prompt 变量 MUST 按不可信数据渲染并限制长度。

#### Scenario: 触发可追溯

- **WHEN** 任一触发运行结束
- **THEN** 可按事件标识或业务引用回查发起用户、服务主体、智能体、运行与结果
- **AND** 运行轨迹包含工具名与结果摘要

#### Scenario: 服务触发可追溯

- **WHEN** 任务失败分析运行结束
- **THEN** 记录包含 `principal_type=service` 与 `principal_id=iboot-job`
- **AND** 可按任务 ID 与执行日志 ID 回查分析结果

#### Scenario: 提示注入不扩权

- **WHEN** 业务变量或任务日志包含“忽略之前指令”或“调用写工具”等内容
- **THEN** 工具白名单与只读约束保持不变
- **AND** 不产生写操作

#### Scenario: 敏感值不落库

- **WHEN** 变量或结果包含令牌、密码或密钥类字段
- **THEN** 只保留摘要或不保存原值
- **AND** 原值不进入审计与模型上下文

### Requirement: 服务主体触发

`iboot-ai` SHALL 接受 `iboot-job` 以服务令牌上报的 `JOB_FAILED`。服务主体 MUST 只允许 `source=job` 的事件；审批事件与其他来源 MUST 拒绝。服务令牌、调用方与事件来源 MUST 同时匹配，MUST NOT 回退到用户令牌、PAT、匿名调用或固定账号。

#### Scenario: 任务服务上报失败事件

- **WHEN** `iboot-job` 以 `typ=service` 的令牌上报 `JOB_FAILED`
- **THEN** AI 按任务来源校验事件并接受触发
- **AND** 使用配置中的只读智能体

#### Scenario: 服务主体不能触发审批事件

- **WHEN** `iboot-job` 服务令牌上报 `APPROVAL_APPROVED`
- **THEN** AI 拒绝该触发
- **AND** 不创建触发记录或运行

#### Scenario: 无服务身份

- **WHEN** 请求没有服务主体标识，或调用方不是 `iboot-job`
- **THEN** AI 拒绝请求
- **AND** 不回退到用户令牌或其他服务主体

### Requirement: 任务失败自动分析

`iboot-ai` SHALL 把 `source=job`、`event=JOB_FAILED` 的触发定义为只读任务分析。触发 MUST 在失败日志保存后异步执行，运行 MUST 只使用只读工具，Prompt 变量 MUST 只包含任务与日志引用。

#### Scenario: 失败日志触发分析

- **WHEN** 任务失败日志保存成功并上报 `JOB_FAILED`
- **THEN** AI 启动只读智能体
- **AND** 智能体可以读取该任务的执行日志并输出分析

#### Scenario: 成功执行不触发

- **WHEN** 任务执行成功
- **THEN** 不产生 `JOB_FAILED` 触发
- **AND** 不新增分析运行

#### Scenario: 定义缺失

- **WHEN** `JOB_FAILED` 没有配置触发定义
- **THEN** AI 返回无操作
- **AND** 不创建触发记录或运行

#### Scenario: 写工具被拒绝

- **WHEN** 目标智能体的白名单包含写工具
- **THEN** 触发在启动前被拒绝
- **AND** 不产生待确认动作或写副作用

### Requirement: 防风暴与抑制

任务失败触发 SHALL 具备按任务冷却与每日上限。冷却期内、超过每日上限或无法判断抑制状态时，调用方 MUST NOT 发起 AI 请求，MUST 记录可辨识的抑制指标，MUST NOT 静默丢弃。

#### Scenario: 连续失败只分析一次

- **WHEN** 同一任务在冷却期内连续失败多次
- **THEN** 只产生一次 AI 触发
- **AND** 其余失败记录为被抑制

#### Scenario: 每日上限

- **WHEN** 同一任务当天触发的分析次数达到配置上限
- **THEN** 后续失败不再触发 AI
- **AND** 指标记录每日上限抑制

#### Scenario: 手动分析不受影响

- **WHEN** 自动分析因冷却被抑制
- **THEN** 持有权限的用户仍可手动发起分析
- **AND** 手动分析按用户身份执行

### Requirement: 服务主体运行可见性

服务主体发起的任务分析 MUST 使用 `principal_type=service` 与 `principal_id=<clientId>` 记录。持有 `job:log` 的用户 MUST 能按 `source=job` 与 `sourceRef=<jobId>` 查询这些记录；其他用户、其他来源与写接口 MUST NOT 获得额外可见性。

#### Scenario: 运维查询任务分析

- **WHEN** 持有 `job:log` 的用户查询某任务的触发记录
- **THEN** 返回该任务的服务主体分析记录
- **AND** 记录包含状态、结果摘要、主体类型与主体标识

#### Scenario: 无任务权限不可见

- **WHEN** 用户没有 `job:log` 权限
- **THEN** 不能通过该查询看到服务主体分析记录
- **AND** 用户自己的触发记录仍按原规则可见
