# Spec Delta

## MODIFIED Requirements

### Requirement: 路径级调用方授权矩阵

服务端 SHALL 按路径模式匹配调用方白名单；规则未覆盖的路径保持既有 JWT/白名单语义。

- 专属规则 MUST 先于通配规则匹配，例如 `/api/auth/scope` 先于 `/api/**`。
- `/internal/**` MUST 只允许明确列出的内部调用方；`/actuator/**` MUST 只允许运维控制台、Prometheus、blackbox 与门户。
- 业务服务的 `/api/**` MUST 默认只允许网关；网关的 `/api/**` MUST 默认只允许门户。
- 网关的 `/console/**` MUST 只允许门户；业务服务的 `/druid/**` MUST 只允许网关。
- 业务服务的 Swagger/OpenAPI 路径 MUST 允许门户与网关：门户直接打开 Swagger UI，网关经 `/console/{service}/**` 加载各模块文档。
- 服务间数据权限查询、AI 管理工具与通知内部接口 MUST 使用显式调用方列表。
- 规则 MUST 可配置，新增调用方 MUST 经过代码评审与回归。

#### Scenario: 内部额度接口只允许审批服务

- **WHEN** `iboot-workflow` 调用系统服务 `/internal/leave/quota/**`
- **THEN** 请求通过授权
- **AND** 其它服务证书访问同一路径时返回 403

#### Scenario: 业务 API 只允许网关

- **WHEN** 业务服务收到携带 `iboot-gateway` 证书的 `/api/**` 请求
- **THEN** 请求进入 JWT 认证
- **AND** 其它服务证书访问同一路径时返回 403

#### Scenario: 探针只能访问监控端点

- **WHEN** Prometheus 或 blackbox 访问 `/actuator/**`
- **THEN** 请求通过授权
- **AND** 普通业务服务证书访问同一路径时返回 403

#### Scenario: 控制台路径只允许预期调用方

- **WHEN** 门户经网关访问 `/console/iboot-auth/druid/index.html`
- **THEN** 网关允许并转发到 `iboot-auth`
- **AND** 门户之外的服务证书访问 `/console/**` 时返回 403
- **AND** 网关之外的服务证书访问业务服务的 `/druid/**` 时返回 403

#### Scenario: 文档路径允许门户与网关

- **WHEN** 门户直接请求业务服务的 `/v3/api-docs`
- **THEN** 请求通过授权
- **AND** 网关经 `/console/{service}/v3/api-docs` 请求同一路径时同样通过
- **AND** 其他服务证书访问时返回 403
