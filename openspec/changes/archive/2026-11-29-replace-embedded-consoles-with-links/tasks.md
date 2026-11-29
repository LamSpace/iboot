# Tasks

## 1. Backend credential API

- [x] 1.1 在系统服务定义控制台 id 到权限码的映射（11 个控制台，含 `governance:nacos`、`monitor:sql`、`server:list` 等），验证单元测试覆盖全部 id 与未知 id
- [x] 1.2 实现凭据查询服务：读取 `sys.console.*` 配置并支持 `SYS_*` 环境变量覆盖，按 `full`/`hint`/`none` 过滤，响应带 `Cache-Control: no-store`；验证测试覆盖 full 返回密码、hint 不含密码、none 返回无需登录
- [x] 1.3 新增 `GET /api/system/consoles/{id}/credentials` 控制器；验证 MockMvc 覆盖有权限 200、无权限 403、未知 id 404，且错误响应不含密码
- [x] 1.4 在 `docs/06-API 集成.md` 记录该接口的路径、权限、full/hint 响应结构；验证文档示例与接口测试一致

## 2. Config migration and environment wiring

- [x] 2.1 新增 `V18__console_link_entries.sql`：修正 Nacos/Silo/Sentinel 地址，删除两个 `*.embed` 键，插入 `sys.console.credentials.mode=hint` 及各控制台 username/password-source；验证 `SchemaMigratorTest` 断言新键存在、embed 键已删除
- [x] 2.2 在 `.env.example` 增加 `SYS_CONSOLE_CREDENTIALS_MODE=full` 与 `SYS_CONSOLE_*_PASSWORD` 映射说明；验证示例文件可被 shell source，且文档中的变量名与示例一致
- [x] 2.3 调整 compose 与 `dev-init.sh`，使 `SYS_CONSOLE_*` 只注入 `iboot-system`；验证宿主机 system 进程环境包含这些变量，其余服务不包含
- [x] 2.4 更新 docs/05、08、11、23、27 中的控制台地址、凭据和 iframe 描述；验证文档里的地址与当前运行配置一致

## 3. Frontend console entry

- [x] 3.1 新增 `src/consoles/registry.ts`，定义 11 个控制台的 id、i18n 键、图标、权限、URL 配置键、开发默认值、链接模式和凭据类型；验证单元测试覆盖 id 唯一性、权限与后端的映射一致
- [x] 3.2 新增 `ConsoleLanding.vue` 与 `useConsoleEntry` 组合函数，支持直连/代理 URL 解析、配置回退、full/hint/none 凭据渲染和复制操作；验证组件测试覆盖相对路径、绝对地址、配置失败回退和 hint 不含密码
- [x] 3.3 补齐 zh-CN/en-US 的入口页 i18n 文案（用途、地址、账号、密码、密码来源、无需登录、调试提示、打开按钮）；验证 `type-check` 与 i18n 键检查通过

## 4. Migrate the eleven console views

- [x] 4.1 迁移 Nacos、Sentinel、SBA 页面到统一入口卡；验证三者分别打开绝对地址、绝对地址和 `/sba`，且页面无 iframe
- [x] 4.2 迁移 Kibana、Grafana、Prometheus、Alertmanager、Thanos、Tempo 页面；验证六者使用绝对地址且无工具栏打开/刷新按钮
- [x] 4.3 迁移 Druid、Swagger 页面；验证链接分别为 `/druid/index.html`、`/swagger-ui/index.html`，通过门户源打开不触发 mTLS 直连
- [x] 4.4 删除 `IframePanel.vue`、各视图的 `TopRight`/`Refresh` 控件、`embed` 逻辑和废弃 i18n 键；验证 `grep -r IframePanel iboot-portal/src` 无结果且前端构建通过
- [x] 4.5 修正 Silo 控制台链接为 HTTPS 并复用统一入口卡；验证 `https://localhost:9001` 可打开、`http` 不再被展示

## 5. Proxy wiring

- [x] 5.1 在 Vite 增加 `/druid`、`/swagger-ui`、`/swagger-ui.html`、`/v3/api-docs`、`/webjars`、`/swagger-resources` 代理并出示客户端证书，移除 `/nacos-console`；验证通过 `https://localhost:5173` 访问三个代理控制台均返回 200
- [x] 5.2 调整 `iboot-portal/nginx.conf`：删除 iframe 用的 `X-Frame-Options` 改写，必要时补 `proxy_redirect`；验证 `nginx -t` 通过且容器部署下三个代理控制台可打开
- [x] 5.3 验证 Nacos 绝对地址 `/next/`、Kibana 登录页和 Sentinel 登录页可直接在新标签页打开，且不再依赖 `/nacos-console` 代理

## 6. Integration verification

- [x] 6.1 运行后端相关测试、前端 lint、type-check 与 build；验证全部通过
- [x] 6.2 依次打开 11 个控制台入口页并点击打开按钮，验证目标页面可达、无 iframe、无重复工具栏按钮
- [x] 6.3 切换 `SYS_CONSOLE_CREDENTIALS_MODE=full|hint` 后刷新入口页，验证 full 展示密码并出现调试提示、hint 只展示账号与来源且接口响应不含密码
- [x] 6.4 以无对应权限的账号调用凭据接口，验证返回 403 且不含账号或密码

## Workflow follow-up

- 评审通过后归档本 change，并确认归档后的 specs 已移除 iframe 内嵌要求。
