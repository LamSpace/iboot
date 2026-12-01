# Spec Delta

## ADDED Requirements

### Requirement: 共享提供者接口的消费者必须用同一份契约桩验证

系统 SHALL 为被多个消费者调用的提供者接口维护一份共享契约，并让每个已知消费者用该契约生成的桩调用真实客户端。

- 共享契约 MUST 断言所有消费者实际解析的字段并集；任一字段被提供者删除或改类型时，提供者构建 MUST 失败。
- 每个消费者 MUST 有独立的消费者测试，断言自己的客户端对桩响应的解析结果。
- 消费者测试 MUST 复用提供者发布的同一份桩，不得为每个消费者复制手工响应体。

#### Scenario: 四个服务解析数据权限范围

- **WHEN** ai、monitor、file、job 分别用 `iboot-system` 的 scope 契约桩调用各自的 `PermissionScopeClient`
- **THEN** 四个客户端各自解析出自己依赖的字段，且这些字段都在契约中被断言

#### Scenario: 提供者删除共享字段

- **WHEN** 提供者从 scope 响应中移除 `superAdmin` 或 `visibleDeptIds`
- **THEN** 提供者构建失败，指出对应契约与缺失字段

#### Scenario: 内部调用不发送版本头

- **WHEN** 内部消费者按现有方式调用 scope 接口且不发送 `Accept-Version`
- **THEN** 契约桩仍匹配，消费者测试通过

### Requirement: 事务性内部接口必须有契约

系统 SHALL 为跨服务的 TCC Try 内部接口维护契约，覆盖成功响应的状态码与响应体结构。

- 提供者验证 MUST 覆盖 Try 的成功状态与响应信封。
- 消费者测试 MUST 绑定全局事务标识并通过真实客户端发起调用。
- 失败分支（鉴权失败、缺少全局事务、额度不足）由既有单元测试覆盖，不纳入契约要求。

#### Scenario: 审批服务发起额度划转 Try

- **WHEN** workflow 在全局事务中通过 `HttpLeaveQuotaTransferClient` 调用 system 的划转 Try 桩
- **THEN** 客户端接受响应，且桩返回的 `transferId` 与 `status=TRYING` 可被解析

#### Scenario: 提供者改变 Try 响应结构

- **WHEN** 提供者移除 Try 响应中的 `status` 或改变成功状态码
- **THEN** 提供者构建失败，指出对应契约与不满足的字段或状态码
