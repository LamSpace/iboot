# Spec Delta

## ADDED Requirements

### Requirement: AI 工具调用的下游接口必须有契约

系统 SHALL 为 AI 智能体工具调用的 system、monitor、job 管理端接口维护消费者驱动契约。

- system 管理端 MUST 覆盖用户列表、部门列表、菜单列表、角色列表与角色详情；角色详情契约 MUST 断言 `menuIds` 与 `deptIds`。
- monitor MUST 覆盖登录日志列表；job MUST 覆盖备份概览与触发备份。
- AI 消费者测试 MUST 用对应提供者的桩调用真实客户端，并断言客户端解析出的字段。
- 提供者删除或改名消费者依赖的字段时，提供者构建 MUST 失败。

#### Scenario: 知识图谱同步解析组织快照

- **WHEN** AI 用 system 契约桩拉取部门、菜单、角色与用户数据
- **THEN** `AdminOrgSnapshotClient` 解析出部门层级、角色 `menuIds`/`deptIds` 与用户 `roleIds`

#### Scenario: 备份工具调用 job 契约

- **WHEN** AI 用 job 契约桩调用备份概览与触发备份
- **THEN** 客户端返回契约声明的响应信封，不抛异常

#### Scenario: 提供者删除组织字段

- **WHEN** 提供者从角色详情中移除 `menuIds` 或从用户列表移除 `roleIds`
- **THEN** 提供者构建失败，指出对应契约与缺失字段

### Requirement: 消费者调用目标必须与提供者服务一致

跨服务消费者 SHALL 调用契约声明的提供者服务；目标服务与契约不一致时，契约测试 MUST 失败。

- 登录日志 MUST 由 monitor 提供；AI 客户端 MUST 使用 monitor 基地址发起调用。
- 网关对同一路径的路由 MUST 指向同一提供者服务。

#### Scenario: 登录日志寻址一致

- **WHEN** AI 查询登录日志
- **THEN** 请求到达 monitor 的登录日志契约桩，而不是 system

#### Scenario: 目标服务与契约不一致

- **WHEN** 消费者把登录日志发往 system，而契约由 monitor 发布
- **THEN** 消费者契约测试失败，指出目标服务与契约提供者不一致
