# Proposal

## Why

门户里共有 11 个监控/治理/运维页面用 iframe 嵌入第三方控制台。引入 mTLS 后，Druid、Swagger、SBA 的直连地址会因拿不到客户端证书而握手失败；Kibana、Grafana 默认禁止跨源嵌入；Sentinel 的跨源 iframe 无法复用登录 Cookie；Nacos 与部分地址还停留在旧协议/旧路径。结果是控制台入口经常白屏或无法登录，且每个页面的工具栏、默认地址和降级逻辑各自重复。

## What Changes

- 移除全部 iframe 控制台页面，统一改为“控制台入口卡”：说明用途、展示访问地址与登录凭据、提供“在新标签页打开”按钮。
- 新增统一的控制台注册表与入口组件，覆盖 Nacos、Sentinel、Kibana、Grafana、Prometheus、Alertmanager、Thanos、Tempo、Druid、Swagger、SBA 共 11 个页面。
- 明确两类链接：
  - 浏览器可直连的控制台使用绝对地址；
  - 受 mTLS 与服务间授权保护的控制台（Druid、Swagger、SBA）使用门户同源代理路径，由 Vite/Nginx 出示门户客户端证书。
- 凭据展示分模式：开发调试期直接展示账号与密码并给出明显提示；生产模式只展示账号与密码来源（环境变量名），不返回明文。
- 凭据读取改为按控制台权限门控的接口，门户不代填、不保存控制台登录态。
- 删除工具栏的“在新窗口中打开”“刷新监控页面”按钮、`IframePanel`、`sys.*.embed` 配置、iframe 专用代理与去 `X-Frame-Options` 逻辑。
- 修正控制台地址：Nacos 使用 `/next/` 绝对地址，Druid/Swagger 使用代理最终路径，Silo Console 改为 HTTPS；补齐 Vite 代理并保留 `SYS_*` 环境变量覆盖机制。
- **BREAKING**：控制台页面不再内嵌任何第三方页面，用户必须在新标签页中登录控制台。

## Capabilities

### New Capabilities

- `console-access`: 统一的门户控制台入口行为，包括控制台注册表、地址解析与两类链接模式、凭据展示模式（full/hint）、按权限读取凭据、禁止 iframe 与自动代填。

### Modified Capabilities

- `governance-console`: 移除开发环境 iframe 内嵌模式与“门户不得展示任何控制台凭据”的绝对限制；Nacos/Sentinel 改为链接式入口，开发期展示凭据、生产期只展示账号与来源。
- `ops-console`: SBA 从同源 iframe 改为同源代理链接入口，保留认证边界与生产内网暴露约束。
- `portal-design-system`: 用“控制台入口页”原型替换“嵌入监控页”原型与 iframe 主题边界要求。

## Impact

- 门户页面：`NacosConsoleView`、`SentinelDashboardView`、`KibanaMonitorView`、`GrafanaMonitorView`、`PrometheusMonitorView`、`AlertmanagerView`、`ThanosQueryView`、`TempoMonitorView`、`ServerMonitorView`、`SqlMonitorView`、`SwaggerView`。
- 门户组件与资源：新增统一入口组件与控制台注册表；删除 `IframePanel.vue`；清理各页面工具栏和 i18n 键。
- 配置：新增 `sys.console.*` 凭据与展示模式配置；移除或废弃 `sys.nacos.console.embed`、`sys.sentinel.dashboard.embed`；修正控制台 URL；继续支持 `SYS_*` 环境变量覆盖。
- 后端：系统服务新增按权限返回控制台凭据的接口及测试；需定义每个控制台对应的权限码。
- 反向代理：Vite 补充 `/druid`、`/swagger-ui`、`/swagger-ui.html`、`/v3/api-docs`、`/webjars`、`/swagger-resources` 代理并出示客户端证书；移除 `/nacos-console`；Nginx 调整重定向与嵌入相关响应头。
- 文档：更新快速开始、部署指南、可观测性、微服务底座、TLS 与零信任文档中的控制台入口、默认地址与凭据说明。
