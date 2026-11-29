# Tasks

## 1. 业务模块暴露 Druid

- [x] 1.1 在 `iboot-auth`、`iboot-file`、`iboot-job`、`iboot-monitor`、`iboot-notify`、`iboot-workflow` 的 `application.yml` 中开启 `spring.datasource.druid.stat-view-servlet`（`url-pattern: /druid/*`、`reset-enable: false`）；验证：启动任一模块后以客户端证书请求 `https://localhost:<port>/druid/index.html` 返回 200。
- [x] 1.2 在 6 个模块的安全白名单中加入 `/druid/**`，并在 `iboot.security.service-authorization.extra-rules` 中增加 `/druid/**` 仅允许 `iboot-gateway`；验证：网关证书访问返回 200，其他服务证书访问返回 403。
- [x] 1.3 在 `docs/23-微服务底座操作指南.md` 补充“各业务模块均提供 Druid 页面、按模块选择访问”的说明；验证：文档中的地址与实现一致。

## 2. 网关控制台通道

- [x] 2.1 在 `iboot-gateway` 的 `application-nacos.yml` 为 7 个模块各新增 `Path=/console/{service}/**` + `StripPrefix=2` 路由；验证：`/console/iboot-auth/druid/index.html` 转发到 `iboot-auth` 的 `/druid/index.html`。
- [x] 2.2 在 `application-local.yml` 增加同样的 7 条静态路由（使用 `IBOOT_*_URI` 覆盖项）；验证：本地 profile 下同一路径转发结果与 nacos profile 一致。
- [x] 2.3 在网关 `iboot.security.service-authorization.extra-rules` 中增加 `/console/**` 仅允许 `iboot-portal`；验证：非门户证书访问返回 403。
- [x] 2.4 在 `GatewayRoutingTest` 中补充控制台路由用例：模块前缀剥离、未知服务名不转发、既有 `/api/**` 路由不变；验证：`mvn -s /home/lam/repo/settings.xml -pl iboot-gateway test` 通过。
- [x] 2.5 在 `docs/06-API 集成.md` 说明 `/console/{service}/**` 的用途、前缀剥离规则与授权边界；验证：文档描述的路径与网关配置一致。

## 3. Swagger 聚合文档

- [x] 3.1 在 `iboot-system` 的 `springdoc.swagger-ui.urls` 中登记 7 个模块，地址为 `/console/{service}/v3/api-docs`；验证：请求 `/v3/api-docs/swagger-config` 返回包含 7 个模块的 `urls`。
- [x] 3.2 在 `docs/06-API 集成.md` 说明聚合文档的模块切换与各模块文档地址；验证：文档步骤可复现。

## 4. 门户入口与代理

- [x] 4.1 在 `consoles/registry.ts` 为控制台定义增加 `scope`（`service`/`instance`）与模块清单，Druid 标记 `instance` 并列出 7 个模块，Swagger 标记 `service`；验证：`cnpm run check:consoles` 通过。
- [x] 4.2 改造 `ConsoleLanding.vue`：控制台有多个模块时展示模块选择器，选中模块决定打开地址；`instance` 范围展示“仅代表一个实例，聚合指标见 Grafana”的提示；补充中英文 i18n；验证：页面在 768px 宽度无横向溢出，暗色模式样式正常。
- [x] 4.3 让 `useConsoleEntry` 支持基础路径 + 模块拼接，Druid 地址解析为 `{base}/{module}/druid/index.html`；验证：选择不同模块得到不同地址，配置读取失败时回退开发默认值。
- [x] 4.4 在 `vite.config.ts` 与 `nginx.conf` 用 `/console` 代理替换 `/druid` 代理；验证：Druid 页面及其 CSS/JS/JSON 资源均经门户同源加载成功。
- [x] 4.5 扩展 `check-console-registry.mjs`，校验注册表模块清单与网关两个 profile 的路由服务名一致；验证：故意删掉一条路由时脚本失败并指出缺失项。
- [x] 4.6 更新 `docs/05-快速开始.md` 与 `docs/23-微服务底座操作指南.md` 中的控制台入口截图/地址说明；验证：文档中的入口地址可直接打开。

## 5. 配置与数据迁移

- [x] 5.1 新增 Flyway 迁移，把 `sys.druid.monitor.url` 从 `/druid/index.html` 更新为 `/console`；验证：`SchemaMigratorTest` 的迁移数量与配置值断言同步更新并通过。
- [x] 5.2 更新 `.env.example` 与 `docs/10-后端配置详解.md` 中 `SYS_DRUID_MONITOR_URL` 的语义（基础路径）；验证：按文档取值能得到预期入口地址。

## 6. 集成验收

- [x] 6.1 启动依赖容器与全部后端模块，逐一打开 7 个模块的 Druid 页面，确认页面数据来自对应模块；验证：任一页面的模块名与所选项一致。
- [x] 6.2 打开聚合接口文档，切换全部 7 个模块，确认每个模块都能加载接口清单；验证：切换无报错、`Try it out` 请求经 `/api` 正常返回。
- [x] 6.3 以非门户、非网关证书分别访问 `/console/**` 与模块的 `/druid/**`，确认返回 403；验证：命令输出与预期一致。

## Workflow follow-up

- 按项目评审要求通过 PR 合并到 `master` 后归档本变更。
