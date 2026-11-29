# Design

## Context

控制台入口已统一为链接式页面（见 `console-access` 主规范），但 `Druid` 与 `Swagger` 仍由门户的 Vite/Nginx 直接代理到单一 `iboot-system`：

- 门户代理按固定上游配置（`vite.config.ts` 的 `systemTarget`、`nginx.conf` 的 `https://iboot-system:8080`），不知道其他模块的存在。
- 7 个业务模块都引入了 Druid 连接池，但只有 `iboot-system` 开启了 `stat-view-servlet`。
- 7 个业务模块都开启了 springdoc，但门户只能打开 `iboot-system` 的文档。
- 网关已具备服务发现（`lb://`）、双向 TLS 与路径级授权，是天然的模块路由点。

## Goals / Non-Goals

**Goals**

- 一个门户代理前缀覆盖全部模块的 Druid 与接口文档，新增模块不需要改门户代理配置。
- 保留“浏览器只接触门户源”的既有边界，不引入新的暴露面。
- 让入口页说清“这个链接指向服务还是一台实例”。

**Non-Goals**

- 不做实例选择器，不提供按 pod/IP 的定向访问。
- 不改 Druid 与 Swagger 自身的鉴权模型。
- 不把模块清单做成动态注册（仍为显式登记）。

## Decisions

### D1. 控制台流量统一走网关的 `/console/{service}/**`

门户只保留一条 `/console` 代理指向网关，网关按服务名路由：

```
浏览器  --/console/iboot-auth/druid/index.html-->  门户(Vite/Nginx)
                                                   |
                                                   +--/console/**--> 网关(出示门户证书)
                                                                       |
                                                                       +--StripPrefix=2--> lb://iboot-auth /druid/index.html
```

**理由**：复用网关已有的服务发现与双向 TLS，门户不再需要知道任何业务模块的地址；新增模块只改网关路由与服务清单。

**配套**：共享授权规则原本把 `/druid/**` 与 Swagger/OpenAPI 路径一起限定为门户；网关转发文档会因此收到 403。实现时把该条拆成两条：`/druid/**` 保持门户（模块用专属规则改为只允许网关），文档路径改为允许门户与网关。

**备选**：门户为每个模块各加一组 Vite/Nginx 代理。被否：配置量随模块数线性增长，且把服务拓扑泄漏到前端构建配置。

### D2. 一种前缀同时服务 Druid 与接口文档

网关路由 `Path=/console/{service}/**` + `StripPrefix=2`：

- `/console/iboot-auth/druid/index.html` → `/druid/index.html`
- `/console/iboot-auth/v3/api-docs` → `/v3/api-docs`

**理由**：每条路由只按服务名分组，不需要为两类控制台各维护一条规则；路径改写规则单一，容易核对。

**依据**：Druid 1.2.28 的统计页使用相对资源路径（`css/…`、`js/…`、`basic.json`），因此在任意前缀下都能完整加载，不需要改写 HTML。

**备选**：每模块两条路由（Druid、文档各一条）。被否：路由数量翻倍，且两条改写规则容易写错。

### D3. Swagger 采用聚合文档，Druid 采用模块选择器

- Swagger：`iboot-system` 的 Swagger UI 保持原地址，`springdoc.swagger-ui.urls` 列出全部模块，文档页右上角切换模块。
- Druid：入口页提供下拉选择模块，按 `/console/{module}/druid/index.html` 打开。

**理由**：Swagger UI 自带模块下拉，聚合后仍是一个入口；Druid 页面无法聚合，只能在入口页做选择。两者都不增加侧边栏卡片数量。

**备选**：每个模块各一张 Druid 卡片。被否：控制台页会从 12 张卡片膨胀到 19 张，且语义重复。

### D4. 控制台登记 `scope`，实例级页面显式提示

控制台注册表新增 `scope: service | instance`：

- `service`：文档内容与实例无关，经负载均衡访问任意实例都等价。
- `instance`：Druid 连接池属于单个进程；多副本时网关只会命中其中一个，页面内容不能代表整体。

实例级入口页展示提示，并把聚合观察指向 Grafana 中按 `application` 标签区分的 `db_connection_*` 指标。

**备选**：为实例级控制台做实例选择器。被否：生产环境（尤其容器编排）通常不能直达单个 pod，需要 port-forward 或调试代理，成本高于收益。

### D5. 配置语义：Druid 地址收敛为基础路径

`sys.druid.monitor.url` 由完整路径改为基础路径（默认 `/console`），门户按所选模块拼接 `/console/{module}/druid/index.html`；`SYS_DRUID_MONITOR_URL` 仍然优先。

**理由**：模块是变量，配置只应描述“控制台通道在哪”，不应复制 N 份模块地址。

### D6. 模块清单显式登记，三处保持一致

模块清单出现在三处：网关路由、门户注册表、`springdoc.swagger-ui.urls`。本次不引入配置中心动态化，改用门户已有的 `check:consoles` 脚本校验注册表模块与网关路由服务名一致，避免静默漂移。

## Risks / Trade-offs

- [Druid 升级后改为绝对资源路径] → 升级 Druid 时回归一次模块前缀加载；校验脚本不覆盖该行为，需人工验收。
- [网关路由在 `local` 与 `nacos` 两个 profile 各写一份，容易漂移] → 校验脚本同时读取两个 profile，缺一条即失败。
- [聚合文档依赖门户部署在源站根路径] → 当前部署即根路径；若将来加子路径，需要给 `springdoc.swagger-ui.urls` 与 `config-url` 统一加前缀。
- [多副本时 Druid 命中随机实例] → 入口页提示 + Grafana 聚合指标；不承诺按实例定向。
- [所有模块都开启 Druid 页面扩大暴露面] → 页面经 mTLS 保护，且服务端新增「`/druid/**` 只允许网关」的授权规则；浏览器只经门户进入。

## Migration Plan

1. 后端模块开启 `stat-view-servlet`、补 `/druid/**` 白名单与授权规则，先发布（此时旧入口仍可用）。
2. 网关发布 `/console/**` 路由与门户专用规则。
3. 门户发布 `/console` 代理与新的模块化入口；同一版本删除 `/druid` 代理。
4. 数据库迁移把 `sys.druid.monitor.url` 更新为 `/console`。

回滚：门户回退到旧版本（旧代理仍在部署包中恢复即可），网关路由保留不影响既有接口；`sys_config` 的值可回退为 `/druid/index.html`。

## Open Questions

- 是否把模块清单收敛到单一配置源（例如共享 Nacos 配置或后端接口），留到模块数量继续增长时再评估。
