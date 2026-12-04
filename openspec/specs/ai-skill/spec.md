# ai-skill Specification

## Purpose
为 AI 工作台提供可复用、可治理的提示词技能：内置技能随代码分发，用户技能按可见性、所有者与审核状态管理，只有通过审核并发布的技能才能被其他用户使用。

## Requirements

### Requirement: 技能来源与标识

系统 SHALL 支持内置、全局与私有三种技能来源。内置技能来自 classpath 且只读，用户技能存于数据库。对外技能标识 MUST 带来源前缀：`builtin.*`、`global.*` 或 `user.<ownerId>.*`。不同来源的同名技能 MUST NOT 互相遮蔽。

#### Scenario: 内置技能只读可见

- **WHEN** 具备 `ai:skill:use` 的用户查询可用技能
- **THEN** 返回的清单包含 `builtin.*` 内置技能
- **AND** 任何用户都不能通过技能接口修改、删除或下架内置技能

#### Scenario: 同名技能不互相遮蔽

- **WHEN** 内置技能与用户私有技能使用相同显示名
- **THEN** 两者以不同的 `builtin.*` 与 `user.<ownerId>.*` 标识分别出现在可用清单中
- **AND** 选择任一标识都能解析到对应内容

#### Scenario: 私有标识带所有者

- **WHEN** 用户 A 创建私有技能
- **THEN** 该技能标识为 `user.<A 的 userId>.*`
- **AND** 用户 B 既不能在清单中看到它，也不能在运行中选中它

### Requirement: 可见性与所有权

`GLOBAL` 技能发布后 MUST 对所有具备 `ai:skill:use` 权限的用户可见；`PRIVATE` 技能 MUST 仅所有者可见、可用。列表与运行解析 MUST 读取当前数据库状态，不得使用会让编辑或下架后仍然可用的缓存。

#### Scenario: 全局技能发布后可见

- **WHEN** 一个 `GLOBAL` 技能进入 `PUBLISHED`
- **THEN** 所有具备 `ai:skill:use` 的用户都能在可用清单中看到它

#### Scenario: 私有技能隔离

- **WHEN** 用户 A 创建或编辑私有技能
- **THEN** 只有用户 A 能查看、使用、修改和删除该技能
- **AND** 其他用户访问该技能返回 404 或 403

#### Scenario: 下架立即生效

- **WHEN** 管理员把一个 `PUBLISHED` 全局技能置为 `SUSPENDED`
- **THEN** 该技能立即从其他用户的可用清单与后续运行中消失
- **AND** 不需要等待缓存过期或重启服务

### Requirement: 全局技能状态机

全局技能状态 SHALL 为 `DRAFT`、`PENDING`、`APPROVED`、`REJECTED`、`PUBLISHED`、`SUSPENDED`。允许的转换为：`DRAFT → PENDING`、`PENDING → APPROVED`、`PENDING → REJECTED`、`APPROVED → PUBLISHED`、`APPROVED → SUSPENDED`、`PUBLISHED → SUSPENDED`、`SUSPENDED → PUBLISHED`。其他转换 MUST 被拒绝且状态保持不变。

#### Scenario: 提交进入待审核

- **WHEN** 所有者提交自己的 `DRAFT` 全局技能
- **THEN** 状态变为 `PENDING`
- **AND** 该技能不出现在其他用户的可用清单中

#### Scenario: 非法转换被拒绝

- **WHEN** 有人尝试把 `DRAFT` 或 `PENDING` 技能直接发布为 `PUBLISHED`
- **THEN** 接口返回冲突错误
- **AND** 技能状态保持原值

#### Scenario: 被驳回后可修改重提

- **WHEN** 审核人驳回一个 `PENDING` 技能
- **THEN** 状态变为 `REJECTED`
- **AND** 所有者修改后状态重新变为 `PENDING`，等待再次审核

#### Scenario: 已发布技能修改后退出他人清单

- **WHEN** 所有者修改一个 `PUBLISHED` 全局技能
- **THEN** 状态立即回到 `PENDING`
- **AND** 该技能立即从其他用户的可用清单与后续运行中消失

#### Scenario: 管理员下架

- **WHEN** 具备 `ai:skill:manage` 的用户下架一个 `PUBLISHED` 技能
- **THEN** 状态变为 `SUSPENDED`
- **AND** 只有具备管理权限的用户可以恢复或删除它

### Requirement: 两阶段审核与发布

全局技能 MUST 先由具备 `ai:skill:review` 的用户审核通过进入 `APPROVED`，再由具备 `ai:skill:publish` 的用户发布进入 `PUBLISHED`。审核通过 MUST 记录审核人，发布 MUST 记录发布人。审核与发布职责可以由不同用户承担。

#### Scenario: 审核通过

- **WHEN** 具备 `ai:skill:review` 且不是所有者的用户审核通过一个 `PENDING` 技能
- **THEN** 状态变为 `APPROVED`
- **AND** 审核人、审核时间与审核结论被持久化

#### Scenario: 发布已审核技能

- **WHEN** 具备 `ai:skill:publish` 的用户发布一个 `APPROVED` 技能
- **THEN** 状态变为 `PUBLISHED`
- **AND** 发布人、发布时间被持久化

#### Scenario: 审核与发布可由同一第二账号完成

- **WHEN** 一个同时具备 `ai:skill:review` 与 `ai:skill:publish` 的第二账号依次审核并通过、发布同一技能
- **THEN** 两次操作都成功
- **AND** 最终状态为 `PUBLISHED`，审核人与发布人均被记录

### Requirement: 四眼原则与提交前置条件

同一用户 MUST NOT 审核自己提交的技能。提交全局技能时，系统 MUST 确认存在除提交者以外具备 `ai:skill:review` 的用户；不存在时提交 MUST 被拒绝并提示需要至少一名其他审核人。该规则不得降级，内置技能与私有技能不受影响。

#### Scenario: 自审被拒绝

- **WHEN** 提交者用自己的令牌调用自己技能的审核接口
- **THEN** 请求返回 403
- **AND** 技能状态保持不变
- **AND** 该次尝试被记录

#### Scenario: 只有一名审核人时禁止提交

- **WHEN** 系统中除提交者外没有任何具备 `ai:skill:review` 的用户
- **THEN** 全局技能提交被拒绝并返回可辨识的「需要至少一名其他审核人」错误
- **AND** 私有技能创建与使用不受影响

#### Scenario: 无审核权限返回 403

- **WHEN** 不具备 `ai:skill:review` 的用户调用审核接口
- **THEN** 返回 403
- **AND** 技能状态与审核字段不变

### Requirement: 技能权限

系统 SHALL 通过 `ai:skill:use`、`ai:skill:create`、`ai:skill:review`、`ai:skill:publish`、`ai:skill:manage` 五个权限码控制技能使用、创建、审核、发布与管理。缺少对应权限的操作 MUST 返回 403 且不产生数据变更。

#### Scenario: 使用权限

- **WHEN** 用户具备 `ai:skill:use`
- **THEN** 可查询可用技能并在智能体运行中选择技能
- **AND** 用户不具备该权限时不能使用技能

#### Scenario: 创建权限

- **WHEN** 用户具备 `ai:skill:create`
- **THEN** 可创建、编辑、删除自己的技能并提交全局审核
- **AND** 不能修改他人的技能

#### Scenario: 管理权限

- **WHEN** 用户具备 `ai:skill:manage`
- **THEN** 可查看所有技能并下架任意全局技能
- **AND** 内置技能仍然不可修改

#### Scenario: 权限不足返回 403

- **WHEN** 用户缺少某操作对应的权限码
- **THEN** 接口返回 403
- **AND** 技能数据、状态与审计字段均不变化

### Requirement: 技能审计

每一次审核、发布、下架 MUST 记录操作人、操作时间与结论，并写入现有操作日志。审计 MUST 能回答「谁在何时对哪个技能做了什么决定」，且自审被拒的尝试也必须留痕。

#### Scenario: 审核审计可追溯

- **WHEN** 审核人通过或驳回一个技能
- **THEN** 技能记录中保存审核人、审核时间与结论
- **AND** 操作日志包含技能标识、操作类型与操作人

#### Scenario: 发布与下架审计

- **WHEN** 发布人或管理员发布、下架一个技能
- **THEN** 记录发布人/操作人与时间
- **AND** 操作日志可查到对应事件

#### Scenario: 自审尝试留痕

- **WHEN** 提交者尝试审核自己的技能并被拒绝
- **THEN** 状态不变
- **AND** 操作日志记录一次被拒绝的自审尝试

### Requirement: 内容约束与私有配额

v1 MUST 只接受单文件 `SKILL.md` 纯文本内容，不接受附件、资源包或可执行文件。单条技能内容 MUST 有大小上限；每个用户的私有技能数量 MUST 有上限，超限时创建 MUST 被拒绝。技能内容 MUST NOT 被当作代码执行。

#### Scenario: 拒绝多文件或资源包

- **WHEN** 用户提交附件、zip 或多个资源文件
- **THEN** 请求被拒绝
- **AND** 不创建技能记录

#### Scenario: 内容超限

- **WHEN** 技能内容超过配置的大小上限
- **THEN** 请求被拒绝并返回可辨识错误
- **AND** 已有技能不被覆盖

#### Scenario: 私有技能数量超限

- **WHEN** 用户已拥有的私有技能数量达到上限后再次创建
- **THEN** 请求被拒绝
- **AND** 已有私有技能保持不变

#### Scenario: 技能不执行代码

- **WHEN** 技能内容包含脚本或要求执行命令的文本
- **THEN** 系统只把其作为提示词文本处理
- **AND** 不启动子进程、不执行脚本、不新增工具

### Requirement: 运行可用技能集

运行时可选择的技能 MUST 仅包括：全部内置技能、所有 `PUBLISHED` 全局技能、以及调用者自己的私有技能。`PENDING`、`APPROVED`、`REJECTED`、`SUSPENDED` 技能与其他用户的私有技能 MUST 不可选；选中不可用技能时运行 MUST NOT 开始。

#### Scenario: 可用技能集正确

- **WHEN** 具备 `ai:skill:use` 的用户查询运行可用技能
- **THEN** 返回内置技能、已发布全局技能和本人私有技能
- **AND** 不返回待审核、已驳回、已下架或他人的私有技能

#### Scenario: 选中不可用技能

- **WHEN** 用户在运行请求中选择一个已下架或无权使用的技能
- **THEN** 请求被拒绝并返回可辨识错误
- **AND** 不创建运行记录、不调用模型、不发起工具调用
