# Spec Delta

## ADDED Requirements

### Requirement: 控制台路径按服务名路由

网关 SHALL 将 `/console/{service}/**` 转发到该服务名对应的注册中心实例，并在转发前剥离 `/console/{service}` 两段路径；未登记的服务名 MUST NOT 被转发；既有接口路由 MUST 不受影响。

- `/console/{service}` 之后的第一段路径 MUST 原样保留，例如 `/console/iboot-auth/druid/index.html` 转发为 `/druid/index.html`、`/console/iboot-auth/v3/api-docs` 转发为 `/v3/api-docs`。
- 同一服务的控制台请求 MUST 与其接口请求使用同一套实例发现与负载均衡规则。
- 控制台路由 MUST NOT 改变 `/api/**` 的既有归属与改写规则。

#### Scenario: 模块控制台页面完整加载

- **WHEN** 浏览器经门户请求某模块的 Druid 页面及其相对资源
- **THEN** 每一步都转发到同一个服务名的实例
- **AND** 浏览器请求的路径始终位于门户源下的 `/console/{service}/` 前缀内

#### Scenario: 模块接口文档可加载

- **WHEN** 聚合文档页请求 `/console/iboot-auth/v3/api-docs`
- **THEN** 网关转发到 `iboot-auth` 的实例
- **AND** 返回该模块的 OpenAPI 文档

#### Scenario: 未登记服务名不转发

- **WHEN** 请求路径中的服务名不在路由清单内
- **THEN** 网关不把请求转发到任何业务实例
- **AND** 返回可定位的错误响应

#### Scenario: 既有接口不受影响

- **WHEN** 前端通过网关请求任一既有 `/api/**` 接口
- **THEN** 转发结果与引入控制台路由前一致
