# service-authorization Specification

## Purpose

在 mTLS 证明调用方身份之后，按客户端证书的 SPIFFE URI SAN（缺失时回退 CN）对服务间请求做路径级授权，使“已认证”进一步收敛为“只能访问被允许的路径”。

## Requirements

### Requirement: 调用方身份由客户端证书确定

服务间请求的调用方身份 SHALL 来自已完成双向 TLS 的客户端证书，MUST NOT 信任请求头或代理注入的标识。

- 身份 MUST 优先取证书 URI SAN 中的 SPIFFE ID；信任域 MUST 为 `iboot.local`。
- SPIFFE ID 的路径 MUST 区分 `service/<name>` 与 `client/<name>`，映射结果 MUST 与既有调用方名称一致。
- 证书没有 SPIFFE ID 时 MAY 回退到 Subject CN，以兼容旧证书；回退 MUST 记录为兼容路径。
- 没有证书或身份无法解析时 MUST 按未授权处理。
- 授权规则 MUST 继续使用稳定的服务名，MUST NOT 绑定证书序列号或过期时间。

#### Scenario: 优先使用 SPIFFE ID

- **WHEN** 客户端证书同时包含 CN `iboot-file` 与 SPIFFE ID `spiffe://iboot.local/service/iboot-system`
- **THEN** 调用方身份被解析为 `iboot-system`
- **AND** 以 `iboot-system` 的规则判定授权

#### Scenario: 旧证书回退到 CN

- **WHEN** 客户端证书没有 URI SAN 但 CN 为 `iboot-gateway`
- **THEN** 调用方身份为 `iboot-gateway`

#### Scenario: 未知信任域被拒绝

- **WHEN** 证书 URI SAN 为 `spiffe://other.local/service/iboot-system`
- **THEN** 不把该 URI 当作有效身份
- **AND** 必要时回退到 CN

#### Scenario: 服务证书识别为服务名

- **WHEN** 网关以带 SPIFFE ID 的 `iboot-gateway` 证书访问系统服务
- **THEN** 过滤器识别调用方为 `iboot-gateway`

#### Scenario: 无法识别时按匿名处理

- **WHEN** 客户端证书既没有可解析的 SPIFFE ID，也缺少可解析的 CN
- **THEN** 调用方身份为空
- **AND** 命中授权规则的路径按未授权处理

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

### Requirement: 未授权请求失败关闭

授权失败 SHALL 在 JWT 认证之前返回 403，且 MUST NOT 调用下游业务逻辑。

- 响应 MUST 使用 JSON 错误体并包含稳定的“调用方无权访问”语义。
- 缺少客户端证书、CN 无法解析或调用方不在白名单时 MUST 拒绝。
- 授权过滤器 MUST NOT 因异常回退为放行；配置为启用时 MUST fail-closed。

#### Scenario: 越权调用被拒绝

- **WHEN** `iboot-file` 证书访问系统服务的 `/api/user/**`
- **THEN** 返回 403
- **AND** 不执行用户查询逻辑

#### Scenario: 授权过滤器异常时拒绝

- **WHEN** 策略配置无法解析或身份提取抛出异常
- **THEN** 命中规则的请求返回 403
- **AND** 不会默认放行

### Requirement: 授权覆盖入口与执行端

授权 SHALL 同时覆盖业务服务执行端、网关入口与运维控制台。

- 八个 Servlet 业务服务 MUST 通过共享内核注册授权过滤器。
- 网关 MUST 在路由转发前校验门户证书；运维控制台 MUST 在页面与实例接口前校验门户证书。
- 门户、Prometheus、blackbox、SBA 与内部服务调用 MUST 保持现有正向链路。
- 授权 MUST NOT 依赖网络位置或来源 IP。

#### Scenario: 网关只接受门户

- **WHEN** 门户以 `iboot-portal` 证书访问网关 `/api/**`
- **THEN** 请求进入 JWT 认证
- **AND** 业务服务证书直接访问网关时返回 403

#### Scenario: SBA 仍可巡检

- **WHEN** `iboot-ops` 以自身证书访问业务服务 `/actuator/**`
- **THEN** 请求通过授权
- **AND** 实例状态与指标保持可用

### Requirement: 授权开关与回归

服务授权 SHALL 由显式开关启用，并 MUST 有正反向回归覆盖。

- 默认值 MUST 为关闭，避免单元测试切片因缺少客户端证书失败。
- Docker 全栈与宿主机开发 MUST 显式启用。
- 回归 MUST 覆盖允许、拒绝、JWT 链路不被覆盖与探针链路。
- 任一越权用例未返回 403 MUST 阻止验收。

#### Scenario: 默认关闭

- **WHEN** 未设置授权开关启动测试上下文
- **THEN** 过滤器不拦截请求
- **AND** 既有单元测试保持通过

#### Scenario: 运行时启用

- **WHEN** 以 `IBOOT_SERVICE_AUTHORIZATION_ENABLED=true` 启动全栈
- **THEN** 越权服务证书得到 403
- **AND** 门户、网关、探针与 SBA 链路正常

### Requirement: 服务间授权可由 OPA 策略决策

服务间授权 SHALL 支持把有序规则交给 OPA 做集中决策，并在 OPA 不可用时失败关闭。

- 配置了 `iboot.security.service-authorization.opa-url` 时，授权判定 MUST 调用 OPA，MUST NOT 继续只依赖本地规则。
- 请求 input MUST 包含调用方、请求路径与按“专属规则优先、公共规则其次”排序的规则列表。
- OPA 策略 MUST 保持 first-match 语义：首个命中规则决定允许或拒绝；未命中任何规则时放行，交给 JWT/白名单。
- OPA 超时、连接失败、非 200 响应或无法解析结果时 MUST 拒绝请求（fail-closed）。
- 网关 WebFlux MUST 使用非阻塞调用；Servlet 路径 MAY 使用同步封装，但 MUST 受同一超时约束。
- `opa-url` 为空时 MAY 回退到本地 `ServiceAuthorizationPolicy`，以支持单元测试与离线排障。
- 回归 MUST 覆盖 OPA 允许、拒绝、本地回退与 OPA 不可用时失败关闭。

#### Scenario: OPA 允许网关访问业务 API

- **WHEN** `iboot-gateway` 证书访问系统服务 `/api/user/**`，且 OPA 可用
- **THEN** OPA 返回允许
- **AND** 请求进入 JWT 认证

#### Scenario: OPA 拒绝越权服务

- **WHEN** `iboot-file` 证书访问 `/api/user/**`
- **THEN** OPA 返回拒绝
- **AND** 服务返回 403，不执行业务逻辑

#### Scenario: OPA 不可用时失败关闭

- **WHEN** `opa-url` 已配置但 OPA 停止或超时
- **THEN** 命中规则的请求被拒绝
- **AND** 不会回退到放行

#### Scenario: 未配置 OPA 时本地回退

- **WHEN** `opa-url` 为空
- **THEN** 使用本地规则做同样的 first-match 判定
- **AND** 既有单元测试保持通过

### Requirement: OPA 决策具备有界重试、缓存与多副本故障切换

服务间授权经 OPA 决策时 SHALL 具备有界重试与可选短 TTL 决策缓存；OPA 多副本 MUST 能容忍单副本故障。

- 客户端 MAY 对连接失败与超时重试，重试次数 MUST 有上限；MUST NOT 对 4xx、策略拒绝或解析失败重试。
- 决策缓存 MUST 默认关闭；开启后 MUST 只保存明确的允许/拒绝结果，MUST 有 TTL 与容量上限，MUST NOT 缓存失败。
- 开启缓存时，全部副本故障的陈旧放行窗口 MUST 不超过缓存 TTL，且 MUST 在文档中登记。
- 部署 MUST 提供多个 OPA 副本与负载均衡；单个副本故障 MUST NOT 导致全部请求被拒绝。
- 缓存关闭（默认）时，全部副本不可用 MUST 立即失败关闭。
- 回归 MUST 覆盖瞬时失败重试、缓存命中、单副本故障与全副本故障。

#### Scenario: 瞬时失败后重试成功

- **WHEN** 首次 OPA 连接失败或超时，第二次请求成功
- **THEN** 授权结果按第二次决策返回
- **AND** 不向调用方暴露内部重试细节

#### Scenario: 缓存命中减少 OPA 调用

- **WHEN** 显式开启缓存后，同一路径与调用方在 TTL 内重复请求
- **THEN** 客户端复用缓存决策
- **AND** 超过 TTL 后重新向 OPA 求值

#### Scenario: 单副本故障仍可用

- **WHEN** 停止一个 OPA 副本，另一个副本健康
- **THEN** 服务间授权继续按策略允许/拒绝
- **AND** 请求不因单副本故障整体失败

#### Scenario: 全部副本故障失败关闭

- **WHEN** 所有 OPA 副本停止或不可达，且缓存为默认关闭状态
- **THEN** 受保护的服务间请求返回 403
- **AND** 不因重试而放行

### Requirement: 内部 Agent 工具端点的调用方

服务间授权 SHALL 为 `/internal/agent-tools/**` 配置显式调用方列表，并 MUST 只允许 `iboot-ai`。该规则 MUST 先于 `/api/**` 与通用 `/internal/**` 规则匹配，其他服务证书与匿名请求 MUST 被拒绝。

#### Scenario: AI 可以调用

- **WHEN** `iboot-ai` 的客户端证书访问 `/internal/agent-tools/approval/todo`
- **THEN** 服务间授权通过
- **AND** 请求进入 JWT 与权限校验

#### Scenario: 其他服务被拒绝

- **WHEN** `iboot-workflow` 或 `iboot-gateway` 的客户端证书访问同一路径
- **THEN** 服务间授权返回 403
- **AND** 请求不进入业务处理

#### Scenario: 无证书被拒绝

- **WHEN** 请求没有可解析的客户端证书身份
- **THEN** 服务间授权按未授权处理
- **AND** 请求不进入业务处理

### Requirement: 内部 Agent 触发端点的调用方

服务间授权 SHALL 为 `/internal/agent-triggers/**` 配置显式调用方列表，并 MUST 只允许 `iboot-workflow` 与 `iboot-job`。该规则 MUST 先于 `/api/**` 与通用 `/internal/**` 规则匹配，其他服务证书与匿名请求 MUST 被拒绝。

#### Scenario: 审批服务可以触发

- **WHEN** `iboot-workflow` 的客户端证书访问 `/internal/agent-triggers/runs`
- **THEN** 服务间授权通过
- **AND** 请求进入 JWT 与权限校验

#### Scenario: 任务服务可以触发

- **WHEN** `iboot-job` 的客户端证书访问 `/internal/agent-triggers/runs`
- **THEN** 服务间授权通过
- **AND** 请求进入 JWT 与权限校验

#### Scenario: 其他服务被拒绝

- **WHEN** `iboot-ai`、`iboot-gateway` 或 `iboot-monitor` 的客户端证书访问同一路径
- **THEN** 服务间授权返回 403
- **AND** 请求不进入业务处理

#### Scenario: 无证书被拒绝

- **WHEN** 请求没有可解析的客户端证书身份
- **THEN** 服务间授权按未授权处理
- **AND** 请求不进入业务处理
