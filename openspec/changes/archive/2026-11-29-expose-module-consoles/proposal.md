# Proposal

## Why

上一步把 iframe 换成链接式入口后，Druid 与 Swagger 仍只指向一个固定实例的 `iboot-system`：其他业务模块虽然各自启用了 Druid 连接池与 springdoc，但它们的 Druid 页面与接口文档在门户里完全不可达。同时，门户把这两类入口都当作同一种“控制台”展示，没有区分“内容与实例无关的服务级页面”和“每个实例各自独立的实例级页面”，多模块或多副本部署时说不清链接到底指向谁。

## What Changes

- 为全部启用 Druid 数据源的业务模块（`iboot-system`、`iboot-auth`、`iboot-file`、`iboot-job`、`iboot-monitor`、`iboot-notify`、`iboot-workflow`）开启 Druid StatViewServlet，并把 `/druid/**` 加入各模块的安全白名单。
- 网关新增统一控制台通道：`/console/{service}/**` 按服务名路由到注册中心实例，并剥离前两段路径；Druid 与接口文档因此共用一套入口，新增模块只改路由与清单。
- 网关的服务间授权矩阵把 `/console/**` 限定为仅门户可调用，浏览器仍然只接触门户源。
- Swagger 改为聚合文档：`iboot-system` 的 Swagger UI 顶部提供模块切换，逐个加载 `/console/{service}/v3/api-docs`；不再为每个模块单独维护一套 UI 入口。
- Druid 入口页提供模块选择器，按模块打开 `/console/{service}/druid/index.html`；入口页明确标注它是“单实例调试页”，多副本时看到的是负载均衡选中的一个实例，聚合指标以 Grafana 为准。
- 控制台注册表新增 `scope`（`service` / `instance`）与模块清单，`Swagger` 标记为服务级、`Druid` 标记为实例级；入口页据此展示不同的提示文案。
- 门户反向代理收敛为一条 `/console` 转发到网关，删除仅指向 `iboot-system` 的 `/druid` 代理。
- **BREAKING**：Druid 入口地址从 `/druid/index.html` 改为 `/console/iboot-system/druid/index.html`，`sys.druid.monitor.url` 的取值收敛为基础路径；旧书签与旧配置值不再可用。

## Capabilities

### New Capabilities

无。本次变更扩展既有的控制台入口与网关能力，不引入新的能力边界。

### Modified Capabilities

- `console-access`: 控制台覆盖范围从“一个系统服务的 Druid/Swagger”扩展到“所有启用相应能力的后端模块”；新增服务级/实例级语义、模块选择与聚合文档要求。
- `api-gateway`: 新增 `/console/{service}/**` 控制台路由与路径剥离约定，要求按注册中心实例路由且不改变既有接口路由。
- `service-authorization`: 授权矩阵新增 `/console/**` 仅允许门户的规则，业务模块的 `/druid/**` 只接受网关调用。
- `portal-design-system`: 控制台入口页原型增加模块选择器、服务级/实例级提示，并保持窄屏与暗色模式要求。

## Impact

- 后端模块配置：6 个业务模块的 `application.yml` 开启 `stat-view-servlet` 并补充 `/druid/**` 安全白名单；`iboot-system` 的 `springdoc.swagger-ui.urls` 列出全部模块。
- 网关：`application-nacos.yml` 与 `application-local.yml` 各新增 7 条 `/console/{service}/**` 路由（`StripPrefix=2`）；`iboot.security.service-authorization.extra-rules` 增加 `/console/**` 仅允许 `iboot-portal`。
- 门户：`consoles/registry.ts` 增加 `scope` 与模块清单；`ConsoleLanding.vue` 增加模块选择器与提示；`useConsoleEntry` 支持模块化地址；`vite.config.ts` 与 `nginx.conf` 用 `/console` 代理替换 `/druid` 代理。
- 配置与数据：`sys.druid.monitor.url` 改为基础路径 `/console`，新增迁移更新默认值；`SYS_DRUID_MONITOR_URL` 覆盖语义同步调整。
- 文档：快速开始、部署指南、可观测性、微服务底座、API 集成文档中的控制台地址与模块清单。
