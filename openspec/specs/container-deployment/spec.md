# container-deployment Specification

## Purpose

定义从干净检出到全栈启动的构建、镜像、编排、启动顺序、健康检查、配置注入、持久化与失败语义，使整套部署可重复、可观测，并且不依赖宿主机预构建产物。

## Requirements

### Requirement: 干净检出可完成全栈构建

部署 SHALL 只依赖容器运行时、编排工具与 Docker Hub，从干净检出完成全部镜像构建与启动。

- 构建 MUST NOT 要求宿主机预先生成 jar、`dist` 或安装 Maven、Node.js、cnpm。
- 基础镜像与运行期镜像 MUST 从 Docker Hub 官方仓库获取，并使用固定的版本标签；MUST NOT 使用浮动标签。
- 对象存储镜像 MUST 使用 Docker Hub 的 `pgsty/silo` 仓库及固定的 `RELEASE.*` 标签；MUST NOT 依赖已不可用的 `minio/minio` 仓库或第三方镜像代理。
- Maven 与 npm 依赖 MUST 通过项目登记的内部镜像地址获取；重复构建 SHALL 复用构建缓存，不重复下载未变化的依赖。
- 构建失败时 MUST 明确指出失败的阶段与镜像，不得静默回退到宿主机构建或其它镜像源。

#### Scenario: 干净检出完成构建并启动

- **WHEN** 在一个没有 `target/`、`dist/`、`node_modules/` 的干净检出上执行部署命令
- **THEN** 全部镜像构建成功
- **AND** 核心服务启动并通过健康检查

#### Scenario: 基础镜像不可用时明确失败

- **WHEN** Docker Hub 不可达，且本地没有所需的对象存储或基础镜像
- **THEN** 构建在拉取阶段失败并指出缺失的镜像
- **AND** 不会改去其它镜像源拉取后继续

### Requirement: 构建阶段与运行期镜像分离

后端镜像 SHALL 采用共享构建阶段与独立运行期镜像的多阶段构建，使整套服务只执行一次完整的 Maven 构建。

- 后端构建 MUST 由一个共享构建阶段一次性产出全部模块的 jar。
- 每个服务的运行期镜像 MUST 只包含该服务自己的 jar、JRE、启动脚本与运行期必需内容。
- 运行期镜像 MUST NOT 包含 Maven、JDK 编译器、构建缓存或项目源码。
- 前端 MUST 使用独立的 Node.js 构建阶段与 nginx 运行阶段，运行期镜像 MUST NOT 包含 Node.js 或 `node_modules`。

#### Scenario: 一次 Maven 构建产出全部后端镜像

- **WHEN** 构建全部后端服务镜像
- **THEN** 多模块 Maven 构建只执行一次
- **AND** 每个运行期镜像包含且只包含对应服务的 jar

#### Scenario: 运行期镜像不含构建工具

- **WHEN** 检查任一后端运行期镜像的内容
- **THEN** 镜像内不存在 `mvn`、`javac`、Maven 本地仓库或项目源码
- **AND** 镜像仍可使用配置的启动脚本运行

### Requirement: 启动顺序由依赖健康状态确定

编排 SHALL 用依赖健康状态表达启动顺序，而不是依赖固定的等待时间。

- MySQL、Redis、Silo、Elasticsearch 与 Nacos MUST 在健康后才允许依赖它们的服务启动。
- 数据库初始化执行者 MUST 在全部后端服务之前启动，并 MUST 以 0 退出后，后端服务才允许启动。
- 系统服务 MUST 健康后，其余后端服务才允许启动，因为这些服务启动时要读取共享库中的配置。
- 网关 MUST 健康后，门户才允许启动，因为门户的 nginx 在启动时解析网关上游地址。
- 集中日志系统 MUST NOT 作为任何服务的启动依赖；其不可用不得阻止服务启动。

#### Scenario: 正常启动顺序

- **WHEN** 编排器启动整套服务
- **THEN** 基础设施先达到健康
- **AND** 数据库初始化以 0 退出
- **AND** 系统服务健康后其余后端服务启动
- **AND** 网关健康后门户启动

#### Scenario: 数据库初始化失败阻断后端

- **WHEN** 数据库初始化执行者以非零退出
- **THEN** 任何后端服务都不会启动
- **AND** 失败信息可从编排状态与初始化日志定位

#### Scenario: 依赖不健康时阻塞下游

- **WHEN** MySQL、Redis、Nacos 或系统服务未达到健康
- **THEN** 依赖它们的服务保持未启动状态
- **AND** 不会因为固定等待时间结束而强行启动

### Requirement: 常驻服务具备健康检查

每个常驻服务 SHALL 定义可被编排器判定的健康检查，一次性任务以退出码作为完成信号。

- 健康检查 MUST 配置检查命令、间隔、超时、重试次数与启动宽限期。
- 健康检查 MUST 反映服务是否已具备接受请求的能力，而不是仅检查容器进程存在。
- 一次性初始化服务 MUST NOT 设置自动重启策略；其退出码 MUST 作为成功或失败的唯一信号。
- 健康检查失败的依赖 MUST 阻止下游服务启动，而不是被忽略。

#### Scenario: 不健康的服务不释放下游

- **WHEN** 某服务的健康检查在宽限期内持续失败
- **THEN** 依赖它的服务保持未启动
- **AND** 编排状态将失败服务标记为不健康

#### Scenario: 一次性初始化只执行一次

- **WHEN** 执行一次完整启动
- **THEN** 数据库初始化执行者运行一次并以 0 退出
- **AND** 不会因重启策略被反复拉起

### Requirement: 容器网络配置不泄漏宿主机地址

容器内的服务间地址 SHALL 使用编排网络中的服务名，外部可见地址 SHALL 使用浏览器可达的地址。

- 数据库、Redis、Elasticsearch、Silo、Nacos、Tempo、Logstash 与认证公钥集地址 MUST 使用服务名或编排网络地址。
- 容器 MUST NOT 继承宿主机配置文件中的 `localhost` 默认值。
- 面向浏览器的授权服务器地址与登录回调地址 MUST 使用外部可达地址，而不是容器内部地址。
- 密钥与凭据 MUST 通过环境变量或编排密钥注入，MUST NOT 写入镜像层或提交到仓库。

#### Scenario: 服务间调用按服务名解析

- **WHEN** 某服务调用另一个服务或中间件
- **THEN** 请求发往编排网络中的服务名
- **AND** 不出现指向容器自身的 `localhost`

#### Scenario: 密钥不进入镜像

- **WHEN** 检查构建产物与镜像层
- **THEN** 镜像内不包含根 `.env` 或其它密钥文件
- **AND** 运行期通过环境变量获得所需密钥

### Requirement: 认证签名密钥跨重启保持稳定

部署 SHALL 持久化认证服务的签名密钥，使认证服务重启后已签发的令牌仍可通过验签。

- 认证服务 MUST 从持久化位置加载签名密钥；密钥不存在时生成并写回，后续启动复用同一把。
- 服务重启后 JWKS 中的 `kid` MUST 保持不变，重启前签发的未过期令牌 MUST 仍可被资源服务器接受。
- 删除密钥卷 MUST 被视为会使全部已签发令牌失效的操作，部署文档 MUST 明确提示。

#### Scenario: 认证服务重启后旧令牌仍有效
- **WHEN** 认证服务重启并重新提供 JWKS
- **THEN** JWKS 的 `kid` 与重启前一致
- **AND** 重启前签发的未过期令牌仍能访问受保护接口

#### Scenario: 密钥卷被删除
- **WHEN** 运维删除认证密钥卷并重启认证服务
- **THEN** 服务生成新的签名密钥
- **AND** 此前签发的令牌不再通过验签，文档已提示该后果

### Requirement: 门户同源后端路径完整代理

门户的反向代理 SHALL 覆盖浏览器同源访问的后端路径，未匹配路径才回退到 SPA 的 `index.html`。

- `/iboot/api` MUST 转发到网关并重写为 `/api/**`。
- `/iboot/ai` MUST 转发到网关并重写为 `/api/ai/**`，且 MUST 支持流式响应（关闭代理缓冲、延长读超时）。
- `/druid` MUST 转发到系统服务的 Druid 监控页面。
- `/swagger-ui.html`、`/swagger-ui/`、`/v3/api-docs`、`/swagger-resources/`、`/webjars/`、`/doc.html` MUST 转发到系统服务的 Swagger 资源。
- `/sba` MUST 转发到运维控制台。
- 未匹配的路径才允许返回 SPA 的 `index.html`。

#### Scenario: AI 页面拿到 JSON 而不是 HTML
- **WHEN** 门户请求 `/iboot/ai/knowledge-bases` 或 `/iboot/ai/agent/agents`
- **THEN** 返回 `application/json`
- **AND** 返回体中不出现 SPA 的 `<!DOCTYPE html>`

#### Scenario: AI 对话保持流式
- **WHEN** 门户请求 `/iboot/ai/chat/stream`
- **THEN** 返回 `text/event-stream`
- **AND** 首个事件与后续 token 事件按顺序到达，不被代理缓冲合并或截断

#### Scenario: Druid 与 Swagger 在门户内加载
- **WHEN** 数据库监控或 Swagger UI 的 iframe 请求 `/druid` 或 `/swagger-ui.html`
- **THEN** 返回对应后端页面或重定向后的页面
- **AND** 不会返回门户的 `index.html`

### Requirement: 持久化与可写目录

有状态组件 SHALL 使用命名卷持久化数据，需要写文件的业务目录 SHALL 在容器内可写。

- MySQL、Redis、Silo、Elasticsearch、Prometheus、Grafana、Alertmanager、Neo4j 与 Tempo 的数据 MUST 使用命名卷持久化。
- 所有服务 MUST 能写入各自的日志目录；日志文件名 MUST 按应用名区分，多个服务共享日志卷时不得互相覆盖。
- 系统、文件与调度服务使用的本地上传目录 MUST 通过共享卷保持一致。
- 非 root 运行的用户 MUST 对日志目录与上传目录具有写权限。
- 数据卷的删除 MUST 只在显式执行清理命令时发生，普通停止或重启 MUST NOT 删除数据。
- 从 MinIO 迁移到 Silo 时，逻辑卷名可变，但既有数据卷的物理名 MUST 通过显式映射继续挂载，MUST NOT 因改名产生新的空卷。

#### Scenario: 重启保留数据

- **WHEN** 停止并重新启动整套服务
- **THEN** 数据库、对象存储与监控数据仍然存在
- **AND** 普通重启不会删除任何数据卷

#### Scenario: 非 root 用户写入日志与上传

- **WHEN** 以非 root 用户启动系统、文件或调度服务
- **THEN** 服务能创建并写入日志文件
- **AND** 服务能写入共享上传目录

### Requirement: 可选组件不阻塞核心启动

核心部署 SHALL 只包含运行应用所必需的组件，可观测性与图数据库组件 SHALL 通过显式开关启用。

- 核心启动 MUST 包含数据库、缓存、对象存储、检索、注册中心、链路追踪后端与全部业务服务。
- 监控、日志展示、告警、长期存储与图数据库 MUST 通过显式 profile 或等价开关启用，默认不参与核心启动。
- 可选组件启动失败 MUST NOT 阻止核心服务启动。
- 集中日志投递失败 MUST 不影响业务请求，且服务恢复后 MUST 自动重新投递。

#### Scenario: 只启动核心组件

- **WHEN** 使用核心启动命令启动整套服务
- **THEN** 业务服务与必需中间件启动
- **AND** 可观测性与图数据库组件不启动

#### Scenario: 集中日志系统不可用

- **WHEN** Logstash 未启动或不可达
- **THEN** 业务服务仍能启动并处理请求
- **AND** 日志文件与控制台输出仍然可用

### Requirement: 部署幂等与失败可定位

部署 SHALL 可重复执行，失败 SHALL 留下足以定位问题的信息。

- 重复执行部署命令 MUST 是幂等的：已存在的镜像可复用，已迁移的数据库不重复迁移，已有数据卷不被覆盖。
- 数据库初始化执行者重复运行 MUST 成功退出，且不重复应用已完成的迁移。
- 任一服务启动失败时，编排器 MUST 返回非零状态并保留失败服务的日志。
- 部署脚本 MUST 提供停止、重建与清理数据的明确入口，清理数据 MUST 需要显式选择。

#### Scenario: 重复部署不破坏已有状态

- **WHEN** 在已部署的环境中再次执行部署命令
- **THEN** 部署成功完成
- **AND** 已有数据与已应用的迁移保持不变

#### Scenario: 启动失败可定位

- **WHEN** 某个服务在宽限期内未达到健康
- **THEN** 部署命令以非零状态结束
- **AND** 输出中能看到失败服务及其最近日志

### Requirement: 基础镜像拉取覆盖全部构建与运行期镜像

镜像拉取 SHALL 覆盖编排与 Dockerfile 使用的全部基础镜像，并使用固定标签。

- 拉取清单 MUST 包含构建阶段与运行期阶段使用的全部基础镜像。
- 所有镜像 MUST 从 Docker Hub 官方仓库拉取，标签 MUST 固定到明确版本，MUST NOT 使用 `latest` 或浮动标签。
- 对象存储镜像 MUST 使用 Docker Hub `pgsty/silo` 的固定 `RELEASE.*` 标签，MUST NOT 从 aityp/SWR 或其它镜像代理重打标签。
- 拉取后的本地标签 MUST 与 Dockerfile 及编排中引用的镜像名一致。
- 重复执行拉取 MUST 是幂等的，已存在的镜像不得导致失败。

#### Scenario: 新机器完成基础镜像准备

- **WHEN** 在一台没有相关基础镜像的机器上执行拉取
- **THEN** 全部构建与运行期基础镜像就绪
- **AND** 后续镜像构建直接使用本地基础镜像，不再访问网络拉取

#### Scenario: 重复拉取成功

- **WHEN** 在已有基础镜像的机器上再次执行拉取
- **THEN** 命令成功结束
- **AND** 不删除正在被使用的镜像

### Requirement: RocketMQ 开发栈与启动隔离

本地编排 SHALL 提供 RocketMQ NameServer、Broker、Proxy、TLS 前置代理与一次性 topic 初始化。TLS 前置代理 MUST 向宿主机提供可达的 gRPC 端点；topic 与消费者组 MUST 在消费者首次订阅前存在或可自动创建。RocketMQ MUST NOT 作为任何业务服务的启动依赖：其不可用 MUST NOT 阻止服务启动、审批提交或通知事件的持久化。

#### Scenario: 干净环境启动

- **WHEN** 从干净环境启动核心编排
- **THEN** NameServer、Broker、Proxy 与 TLS 前置代理达到健康状态
- **AND** 通知 topic 与消费者组已创建
- **AND** 业务服务全部启动

#### Scenario: broker 未就绪不阻塞业务启动

- **WHEN** RocketMQ broker 尚未就绪或启动失败
- **THEN** 业务服务仍然启动并处理请求
- **AND** 审批提交成功，通知事件保留在 outbox 中等待补投

#### Scenario: 宿主机应用连接 Proxy

- **WHEN** 应用以宿主机进程方式运行并按映射端口连接 TLS 前置代理
- **THEN** 前置代理返回的路由端点可从宿主机访问
- **AND** 生产者与消费者可完成收发

#### Scenario: topic 尚未创建时消费者不拖垮服务

- **WHEN** 消费者启动时通知 topic 尚不存在
- **THEN** 消费者在后台重试订阅
- **AND** 通知服务本身保持启动并可处理其它请求

### Requirement: Kafka 日志缓冲栈与启动隔离

本地编排 SHALL 提供 KRaft 模式的单进程 Kafka，作为集中日志链路的缓冲层。Kafka MUST NOT 作为任何服务的启动依赖：其不可用 MUST NOT 阻止服务启动或请求处理。

- Kafka MUST 以 KRaft 模式运行，MUST NOT 部署 ZooKeeper。
- Kafka MUST 使用编排网络服务名对外提供地址，并 MUST 额外提供宿主机可达的监听地址，供宿主机进程与运维工具连接。
- Kafka 数据 MUST 使用命名卷持久化，普通停止或重启 MUST NOT 删除。
- Kafka 的容器内存上限 MUST 明确配置，使本机资源占用可预期。
- 健康检查 MUST 反映 broker 能否接受生产与消费，而不是仅检查容器进程存在。
- 集中日志系统与消息队列任一不可用，MUST NOT 阻止业务服务启动。

#### Scenario: 干净环境启动

- **WHEN** 从干净环境启动核心编排
- **THEN** Kafka 达到健康状态，日志 topic 初始化完成
- **AND** 业务服务全部启动并通过健康检查

#### Scenario: broker 未就绪不阻塞业务启动

- **WHEN** Kafka 尚未就绪或启动失败
- **THEN** 业务服务仍然启动并处理请求
- **AND** 控制台与文件日志保持可用

#### Scenario: 宿主机进程连接 Kafka

- **WHEN** 应用或运维工具以宿主机进程方式按映射端口连接 Kafka
- **THEN** 返回的路由地址可从宿主机访问
- **AND** 生产者与消费者可完成收发

#### Scenario: 健康检查反映真实可用性

- **WHEN** broker 进程存在但无法接受生产请求
- **THEN** 健康检查不将其判定为健康

### Requirement: 日志 topic 的初始化与保留

编排 SHALL 以一次性任务幂等创建日志 topic，并为其设定短保留期，使消息队列只承担缓冲而不承担长期存储。

- 初始化任务 MUST 在服务投递日志之前完成，重复执行 MUST 成功退出且不重建已有 topic。
- 日志 topic MUST 固定分区数与副本数，MUST NOT 依赖自动创建 topic。
- 日志 topic 的保留期 MUST 为 24 小时；超出保留期的记录 MUST 被清理。
- 集中日志系统的保留期 MUST 独立配置，MUST NOT 与消息队列保留期绑定。
- 消费组 MUST 在重启后从已提交位点继续消费，无需重建 topic。

#### Scenario: 重复执行初始化

- **WHEN** 在已存在日志 topic 的环境中再次执行初始化任务
- **THEN** 任务以 0 退出
- **AND** topic 的分区数与保留期保持不变

#### Scenario: 保留期到期清理

- **WHEN** 日志在 topic 中存放超过 24 小时
- **THEN** 超出保留期的记录被清理
- **AND** 集中日志系统中的历史记录不受影响

#### Scenario: 消费者重启后续消费

- **WHEN** 日志消费进程重启
- **THEN** 从已提交位点继续消费
- **AND** 无需重建 topic 或重新初始化

### Requirement: 门户对外只提供 TLS 入口

全量容器部署中，门户 SHALL 对外提供 HTTPS 入口，明文端口只用于重定向。

- 门户 nginx MUST 监听 443 并加载本地证书；80 MUST 只返回到 HTTPS 的 301。
- 门户到网关、系统服务与运维控制台的代理 MUST 保留原始 Host，使认证服务按公开来源生成页面与回调地址。
- 门户到上游的 HTTPS 代理 MUST 出示门户客户端证书，并通过本地 CA 校验上游服务端证书。
- 门户镜像 MUST 暴露 443；编排 MUST 同时发布 80 与 443。
- 门户健康检查 MUST 使用本地 CA 校验 HTTPS，MUST NOT 以跳过证书校验的方式通过。

#### Scenario: 容器部署门户可 HTTPS 访问

- **WHEN** 启动全量容器部署并访问门户
- **THEN** 页面通过 443 加载，证书由本地 CA 签发
- **AND** 80 端口返回 301

#### Scenario: 健康检查使用 CA

- **WHEN** 编排器执行门户健康检查
- **THEN** 检查请求通过本地 CA 校验 HTTPS
- **AND** 检查命令中没有关闭证书校验的参数

#### Scenario: 门户上游双向 TLS 成功

- **WHEN** 门户把 `/api` 请求代理到网关
- **THEN** 网关接受门户出示的客户端证书
- **AND** 请求返回业务响应或预期的鉴权状态

### Requirement: 证书与公开来源在构建和运行期注入

门户镜像与编排 SHALL 从运行环境获得证书与公开来源，不得把私钥或环境特定的 issuer 固化进镜像。

- 证书 MUST 通过只读挂载或构建期注入进入容器，私钥 MUST NOT 出现在镜像层或版本管理中。
- 门户构建 MUST 接受公开来源参数并向 Vite 注入 `VITE_OIDC_ISSUER`；Docker 模式的默认值 MUST 为 `https://localhost`。
- 宿主机开发模式 MUST 使用自己的 HTTPS 来源，不得复用 Docker 的 issuer 默认值。
- 启动脚本 MUST 在编排启动前确保证书存在；证书缺失时 MUST 明确失败，而不是以无证书的明文模式继续。

#### Scenario: 构建期注入 issuer

- **WHEN** 构建门户镜像
- **THEN** `VITE_OIDC_ISSUER` 来自构建参数，默认值为 Docker 公开来源
- **AND** 镜像内不包含证书私钥

#### Scenario: 证书缺失时明确失败

- **WHEN** 启动全量部署但证书尚未生成
- **THEN** 启动脚本在拉起容器前失败
- **AND** 输出生成证书的命令

### Requirement: 数据面证书与服务 TLS 编排

容器编排 SHALL 为业务服务与数据面组件挂载各自需要的证书，并让服务端口在双向 TLS 下正常工作。

- 网关、业务服务与运维控制台 MUST 挂载本服务证书、私钥与信任库；证书 MUST 同时支持服务端与客户端用途。
- 门户 MUST 挂载门户证书并把它作为访问上游的客户端身份。
- Prometheus 与 blackbox MUST 挂载各自的探针客户端证书，用于抓取服务端口与执行证书探针。
- MySQL、Redis、Silo、Neo4j 的服务端 MUST 只提供 TLS 端口，容器内不得回退为明文。
- 服务健康检查 MUST 优先使用 TCP 探活，避免把“未带客户端证书”误判为服务不健康；门户与数据面健康检查 MUST 使用本地 CA。
- 证书缺失、信任库不匹配或客户端证书用途缺失时，容器 MUST 启动失败或健康检查失败，MUST NOT 以明文模式继续。

#### Scenario: 服务与数据面均加载证书

- **WHEN** 启动全量容器部署
- **THEN** 服务与数据面容器都加载各自的本地证书
- **AND** 服务端口只接受带客户端证书的 TLS

#### Scenario: 探针证书可用

- **WHEN** 编排启动 Prometheus 与 blackbox
- **THEN** 两者加载各自的客户端证书
- **AND** 服务指标抓取与证书探针成功

#### Scenario: 健康检查使用 CA

- **WHEN** 编排器执行门户或数据面健康检查
- **THEN** 检查请求使用本地 CA
- **AND** 检查命令中没有关闭证书校验的参数

#### Scenario: 证书缺失时失败

- **WHEN** 证书未生成、被移除或缺少 `clientAuth` 用途
- **THEN** 启动或健康检查失败
- **AND** 不会以明文或单向 TLS 模式继续

### Requirement: Kafka 日志缓冲栈只提供 SSL 监听

容器编排中的 Kafka SHALL 在容器内、宿主机与 controller 监听上只接受 SSL，并继续作为非启动依赖运行。

- broker MUST 挂载包含私钥的 keystore 与本地 CA 信任库，MUST NOT 以 PLAINTEXT 提供服务监听。
- 容器内服务、`kafka-init`、健康检查与宿主机运维工具 MUST 使用带 truststore 的 SSL 客户端配置。
- Kafka 数据 MUST 继续使用命名卷持久化；普通停止或重启 MUST NOT 删除。
- Kafka 不可用 MUST NOT 阻止任何业务服务启动；集中日志投递失败 MUST 只降级为本地日志。

#### Scenario: 干净环境以 SSL 启动

- **WHEN** 从干净环境启动核心编排
- **THEN** Kafka 的三个监听只接受 SSL 并达到健康状态
- **AND** 日志 topic 初始化完成

#### Scenario: 健康检查使用 SSL

- **WHEN** 编排器执行 Kafka 健康检查
- **THEN** 检查使用 truststore 与本地 CA 完成 SSL 连接
- **AND** 检查命令中没有 PLAINTEXT 回退

#### Scenario: 明文客户端无法初始化

- **WHEN** `kafka-init` 或运维工具以 PLAINTEXT 连接 broker
- **THEN** 初始化或命令失败并指出协议错误

### Requirement: 日志与检索面证书编排

编排 SHALL 为 Elasticsearch 及其全部日志与检索客户端挂载同一份本地证书，并让健康检查通过 CA 与凭据执行。

- Elasticsearch MUST 加载 HTTP 与 transport 证书，MUST 启用 security，MUST NOT 以匿名明文模式启动。
- Logstash、Kibana、Grafana 与 elasticsearch-exporter MUST 挂载本地 CA，并在连接 Elasticsearch 时启用校验。
- ES 凭据 MUST 从 `.env` 或编排环境注入，MUST NOT 出现在 compose 文件、镜像或版本管理中。
- 健康检查 MUST 使用本地 CA 与有效凭据；MUST NOT 使用 `-k`、`--insecure` 或等价跳过校验参数。
- 证书缺失、凭据缺失或信任库不匹配时，容器 MUST 启动失败或健康检查失败，MUST NOT 回退为明文。

#### Scenario: 服务与日志栈都加载证书

- **WHEN** 启动全量容器部署
- **THEN** Elasticsearch 与全部日志客户端容器都加载本地证书
- **AND** 客户端到 Elasticsearch 的连接通过本地 CA 校验

#### Scenario: 证书缺失时失败

- **WHEN** 证书未生成或被移除
- **THEN** Elasticsearch 或其日志客户端启动或健康检查失败
- **AND** 不会以明文模式继续

#### Scenario: 凭据错误时健康检查失败

- **WHEN** 编排注入的 ES 凭据与集群不一致
- **THEN** 依赖 Elasticsearch 的客户端健康检查失败
- **AND** 失败信息指向认证错误

### Requirement: Nacos TLS 编排

容器编排 SHALL 为 Nacos 挂载本地 keystore 与 CA，并让健康检查、客户端与控制台通过 TLS 工作。

- Nacos MUST 挂载 `/certs` 并启用 HTTP/控制台 HTTPS 与 gRPC TLS。
- 后端服务 MUST 通过 `JAVA_TOOL_OPTIONS` 获得 Nacos client TLS 系统属性与客户端证书；MUST NOT 只依赖环境变量名猜测。
- Nacos 健康检查 MUST 使用 `--cacert` 访问 HTTPS 控制台；MUST NOT 使用 `-k`。
- 门户的 Nacos 控制台地址 MUST 使用 `https://`；Docker 默认 URL MUST 为 `https://localhost:8849`。
- 证书缺失或客户端属性缺失时，Nacos 或依赖服务 MUST 启动失败或健康检查失败，MUST NOT 回退明文。

#### Scenario: Nacos 以 TLS 启动

- **WHEN** 从干净环境启动核心编排
- **THEN** Nacos 的 HTTP、控制台与 gRPC 均只接受 TLS
- **AND** 后端服务全部注册成功

#### Scenario: 健康检查使用 CA

- **WHEN** 编排器执行 Nacos 健康检查
- **THEN** 检查使用本地 CA 访问 HTTPS 控制台
- **AND** 命令中没有跳过校验参数

#### Scenario: 证书缺失时失败

- **WHEN** Nacos keystore 未生成或被移除
- **THEN** Nacos 启动或健康检查失败
- **AND** 不会以明文模式继续

### Requirement: 宿主机端口按暴露等级绑定

部署 SHALL 只把门户的 HTTP/HTTPS 端口绑定到全部网卡，其余发布到宿主机的端口 MUST 只绑定回环地址；不需要宿主机访问的端口 MUST NOT 发布。

- 门户的 80 与 443 MUST 绑定 `0.0.0.0`，作为唯一跨网卡入口。
- 业务服务、中间件、控制台与可观测 UI 的宿主端口 MUST 绑定 `127.0.0.1`。
- RocketMQ MUST 只发布 TLS 前置代理的 `127.0.0.1:18081`；Proxy 的原生 8080/8081 MUST NOT 发布。
- Logstash、SkyWalking Banyandb、Thanos 组件、各 exporter 与 SkyWalking OAP 的内部端口 MUST NOT 发布到宿主机。
- 宿主机开发 MUST 继续通过 `localhost` 访问其所需的中间件与服务端口；MUST NOT 依赖机器 LAN 地址。

#### Scenario: 只有门户对其它主机可见

- **WHEN** 从同一网段的另一台主机访问本机端口
- **THEN** 只有 80 与 443 可连接
- **AND** MySQL、Redis、Elasticsearch、Nacos、Kafka 与服务端口均不可连接

#### Scenario: 宿主机开发仍可访问中间件

- **WHEN** 宿主机进程通过 `localhost` 连接 MySQL、Redis、Silo、Elasticsearch、Nacos、Seata、Kafka 或 RocketMQ TLS 入口
- **THEN** 连接成功
- **AND** 无需修改现有地址或新增启动参数

#### Scenario: 内部端口不再发布

- **WHEN** 检查编排容器的端口映射
- **THEN** Logstash、SkyWalking Banyandb、Thanos 组件与 exporter 没有宿主机映射
- **AND** Prometheus 在编排网络内完成抓取

#### Scenario: RocketMQ 只发布 TLS 入口

- **WHEN** 检查 RocketMQ 的宿主机端口
- **THEN** 只有 `127.0.0.1:18081` 映射到 `rocketmq-tls`
- **AND** 18080 与 Proxy 的 8081 不再映射

### Requirement: 容器网络按角色分段

编排 SHALL 把容器划分到 `edge`、`app`、`data`、`obs`、`mq` 与 `tx` 网络，每个服务 MUST 只加入其职责所需的最少网络。

- 门户 MUST 只加入 `edge`，并 MUST NOT 加入承载数据面的网络。
- 网关 MUST 加入 `edge` 与 `app`；需要注册中心或配置中心的组件 MUST 同时加入 `data`。
- 业务服务 MUST 加入 `app`，并按实际依赖加入 `data`；`iboot-workflow` 与 `iboot-system` 另须加入 `tx`。
- MySQL、Redis、Silo、Elasticsearch、Nacos、Kafka 与 Tempo MUST 只加入 `data`。
- RocketMQ NameServer、Broker、Proxy 与初始化任务 MUST 只加入 `mq`；`rocketmq-tls` MUST 加入 `app` 与 `mq`。
- Seata MUST 只加入 `tx`；其它服务 MUST NOT 加入 `tx`。
- 可观测组件 MUST 按抓取或存储关系加入 `obs`，需要访问数据面时再加入 `data`。

#### Scenario: 门户不能直达数据面

- **WHEN** 从门户容器尝试连接 MySQL、Redis、Elasticsearch 或 Nacos
- **THEN** 连接失败
- **AND** 门户仍能通过 `edge` 访问网关、系统服务与运维控制台

#### Scenario: 业务服务可访问其依赖

- **WHEN** 业务服务连接 MySQL、Redis、Nacos、Silo 或其调用的其它服务
- **THEN** 连接成功
- **AND** 不因网络分段出现解析或超时错误

#### Scenario: 可观测组件仍能抓取与存储

- **WHEN** Prometheus 抓取业务服务与 exporter，Grafana 查询 Elasticsearch 与 Prometheus
- **THEN** 抓取与查询成功
- **AND** Thanos 与 Tempo 仍可读写 Silo

#### Scenario: 非事务服务不能直达 Seata

- **WHEN** `iboot-file` 等非 `tx` 服务尝试连接 `seata-server:8091`
- **THEN** 解析或连接失败
- **AND** `iboot-workflow` 与 `iboot-system` 仍可连接

#### Scenario: 应用不能直连 RocketMQ Proxy

- **WHEN** `iboot-file` 尝试连接 `rocketmq-proxy:8081`
- **THEN** 解析或连接失败
- **AND** 它仍可通过 `rocketmq-tls:8081` 使用 TLS 入口

### Requirement: 暴露面回归门禁

回归 SHALL 检查宿主机端口绑定、非回环地址可达性、容器网络连通矩阵与 mq/tx 隔离，任一不符合 MUST 导致失败。

- 检查 MUST 断言只有门户 80/443 绑定 `0.0.0.0`，其余已发布端口绑定回环地址。
- 检查 MUST 断言通过宿主机非回环地址访问内部端口失败。
- 检查 MUST 在容器运行时执行门户到数据面的负向连通性，以及业务服务到依赖的正向连通性。
- 检查 MUST 验证非 `tx` 服务无法访问 Seata、非 `mq` 服务无法直连 RocketMQ Proxy，且 TLS 入口可用。
- 检查 MUST 验证 RocketMQ 18081 明文连接失败、TLS 握手成功。
- 容器不可用时 MUST 明确跳过容器矩阵，但仍执行端口绑定检查。
- 检查 MUST 接入全量回归与 CI，不得只作为手工步骤。

#### Scenario: 内部端口意外公开

- **WHEN** 任一内部端口绑定到 `0.0.0.0`
- **THEN** 暴露面检查失败并指出该端口
- **AND** 环境不得被判定为可验收

#### Scenario: 网络分段被破坏

- **WHEN** 门户容器能够连接 MySQL、Redis、Elasticsearch 或 Nacos
- **THEN** 网络矩阵检查失败并指出可达的目标
- **AND** 不会只告警后继续

#### Scenario: mq/tx 隔离被破坏

- **WHEN** 非 `tx` 服务能连接 Seata，或非 `mq` 服务能直连 RocketMQ Proxy
- **THEN** 暴露面检查失败并指出越界的源与目标
- **AND** 环境不得被判定为可验收

#### Scenario: 容器未运行

- **WHEN** 宿主机开发模式只运行了部分容器
- **THEN** 端口绑定检查仍然执行
- **AND** 容器网络矩阵被明确标记为跳过

### Requirement: 中间件账号初始化先于业务服务

编排 SHALL 在业务服务启动前创建或更新中间件账号，初始化 MUST 幂等，失败 MUST 阻止后续启动。

- MySQL 业务账号与 exporter 账号 MUST 在 db-init 与业务服务之前就绪。
- Nacos 受管账号 MUST 在服务注册与 `sentinel-init` 之前就绪。
- 初始化任务 MUST 可在已有数据卷上重复执行，MUST NOT 重复创建或重置已存在的账号。
- 初始化失败 MUST 以非零退出并阻止依赖服务启动。

#### Scenario: 账号先于服务就绪

- **WHEN** 启动全量编排
- **THEN** 账号初始化任务以 0 退出
- **AND** 业务服务随后启动并完成认证连接

#### Scenario: 重复启动不重置账号

- **WHEN** 在已有数据卷上再次启动
- **THEN** 账号初始化任务成功退出
- **AND** 账号口令与现有数据保持不变

#### Scenario: 初始化失败阻断服务

- **WHEN** 账号初始化任务失败
- **THEN** db-init 与业务服务不启动
- **AND** 编排状态指出失败任务

### Requirement: 健康检查与运维脚本使用受管凭据

容器的健康检查与运维脚本 SHALL 使用与业务相同的受管凭据完成认证，MUST NOT 依赖免认证或默认口令。

- MySQL、Redis 与 Silo 的健康检查 MUST 携带认证信息；Nacos 的只读 readiness 端点 MAY 匿名，但管理/写入脚本 MUST 认证。
- 回归与初始化脚本 MUST 从环境读取凭据，MUST NOT 在脚本中硬编码可用的默认口令。
- 凭据错误或缺失时，健康检查 MUST 失败，MUST NOT 判定为健康。

#### Scenario: 健康检查完成认证

- **WHEN** 编排器执行 Redis、MySQL、Silo 或 Nacos 健康检查
- **THEN** 检查携带受管凭据并通过
- **AND** 输出中没有跳过认证的参数

#### Scenario: 凭据错误导致不健康

- **WHEN** 健康检查使用错误凭据
- **THEN** 检查失败
- **AND** 依赖服务保持未启动

### Requirement: 可观测控制台不提供匿名管理权限

Grafana 与 Sentinel 等可观测控制台 SHALL 区分只读查看与管理操作；匿名访问 MUST NOT 获得管理权限，管理员凭据 MUST 来自环境注入。

- Grafana 匿名访问 MAY 保留用于门户内嵌看板，但匿名角色 MUST 至多拥有 Viewer 权限。
- Grafana 管理员口令 MUST 从环境或密钥注入；编排与示例配置 MUST NOT 硬编码可用口令。
- 非本地部署 MUST 要求显式提供管理员口令，缺失时编排 MUST 在启动前失败。
- Sentinel 在本地开发 MAY 关闭登录；非本地部署 MUST 开启登录并注入账号与口令。
- 控制台的宿主机端口 MUST 继续只绑定回环地址。

#### Scenario: 匿名用户不能执行管理操作

- **WHEN** 未登录客户端请求 Grafana 管理接口或修改数据源
- **THEN** 请求返回未认证或禁止
- **AND** 匿名用户仍可查看已授权的只读看板

#### Scenario: 管理员口令缺失时部署失败

- **WHEN** 非本地部署未设置 Grafana 管理员口令
- **THEN** 编排在启动容器之前失败
- **AND** 不会使用仓库内默认口令启动

#### Scenario: 生产环境 Sentinel 必须登录

- **WHEN** 非本地部署启动 Sentinel 控制台而未配置账号口令
- **THEN** 编排失败或因鉴权开启而拒绝匿名访问
- **AND** 匿名请求不能修改规则

### Requirement: RocketMQ TLS 前置与 mq 网络编排

编排 SHALL 为 RocketMQ 提供只接受 TLS 的前置代理，并把 NameServer、Broker、Proxy 与初始化任务隔离在专用 `mq` 网络。

- 前置代理 MUST 使用 `ssl_preread` 只转发 TLS ClientHello；非 TLS 连接 MUST 被关闭。
- 前置代理 MUST 同时加入 `app` 与 `mq`；RocketMQ NameServer、Broker、Proxy 与初始化任务 MUST 只加入 `mq`。
- 应用 MUST 连接 `rocketmq-tls:8081`；宿主机 MUST 只发布前置代理的 `127.0.0.1:18081`，MUST NOT 发布 Proxy 的明文端口。
- 业务服务 MUST NOT 依赖 RocketMQ 启动；Proxy 不可用时审批提交与通知事件持久化 MUST 仍然成功。
- 文档 MUST 保留“客户端不校验服务端证书、无 ACL”的边界，MUST NOT 宣称 mTLS 或零信任。

#### Scenario: TLS 前置代理启动

- **WHEN** 启动核心编排
- **THEN** `rocketmq-tls` 监听 8081 并通过本地证书完成 TLS 握手
- **AND** RocketMQ Proxy 仍保持健康

#### Scenario: 明文被前置代理拒绝

- **WHEN** 客户端以明文连接 `localhost:18081`
- **THEN** 连接被关闭或不返回代理响应
- **AND** TLS 客户端仍可完成握手

#### Scenario: 应用只走 TLS 入口

- **WHEN** workflow 或 notify 发送/消费通知事件
- **THEN** 连接发往 `rocketmq-tls:8081`
- **AND** 事件投递与消费成功

#### Scenario: Proxy 不可用不阻塞审批

- **WHEN** RocketMQ Proxy 停止运行
- **THEN** 审批提交成功
- **AND** 通知事件保留在 outbox 中等待补投

### Requirement: Seata 网络隔离编排

编排 SHALL 为 Seata 建立专用 `tx` 网络，使控制面只对 `iboot-workflow` 与 `iboot-system` 可达。

- `seata-server` MUST 只加入 `tx`；MUST NOT 加入 `data`。
- `iboot-workflow` 与 `iboot-system` MUST 加入 `tx`；其余服务 MUST NOT 加入 `tx`。
- Seata 的 8091 MUST 继续只绑定宿主机回环地址，MUST NOT 新增跨网卡发布。
- 编排 MUST NOT 为 Seata 伪造原生 TLS/认证；文档 MUST 把其登记为显式例外。

#### Scenario: 事务参与方可解析 Seata

- **WHEN** `iboot-workflow` 或 `iboot-system` 连接 `seata-server:8091`
- **THEN** 连接成功
- **AND** Seata AT/TCC 回归通过

#### Scenario: 其它服务无法解析 Seata

- **WHEN** 非 `tx` 网络服务尝试解析或连接 `seata-server:8091`
- **THEN** 解析或连接失败
- **AND** 该结果由暴露面回归覆盖

#### Scenario: Seata 端口仍只回环发布

- **WHEN** 检查宿主机端口映射
- **THEN** 8091 只绑定 `127.0.0.1`
- **AND** 其它主机无法连接

### Requirement: 服务授权开关注入

Docker 全栈编排与宿主机开发启动 SHALL 显式启用服务间授权，默认关闭只用于测试上下文。

- Docker 的服务公共环境 MUST 注入 `IBOOT_SERVICE_AUTHORIZATION_ENABLED=true`，网关与运维控制台同样继承。
- 宿主机 `dev-init.sh` MUST 在启动 Java 进程前导出同一开关。
- 未设置该开关时服务 MUST 保持既有行为，避免单元测试切片因缺少客户端证书失败。
- 启用后，门户、Prometheus、blackbox、SBA 与内部服务调用的证书 MUST 已在授权矩阵中登记。

#### Scenario: Docker 全栈启用授权

- **WHEN** 启动核心编排
- **THEN** 各服务与网关都启用服务授权
- **AND** 越权服务证书访问命中路径时返回 403

#### Scenario: 宿主机开发启用授权

- **WHEN** 以 `dev-init.sh` 启动后端
- **THEN** Java 进程带有服务授权开关
- **AND** 门户与探针链路正常

#### Scenario: 测试上下文不启用

- **WHEN** 单元测试未注入该开关
- **THEN** 授权过滤器不拦截请求
- **AND** 测试用例保持原有结果

### Requirement: 运行期镜像以非 root 用户运行

所有运行期镜像（后端服务、运维控制台与门户）SHALL 以非 root 用户运行，并在 Kubernetes 中使用非 root 安全上下文。

- 后端、运维控制台与门户镜像 MUST 以固定的非 root UID/GID（999）运行，容器内缓存、日志与临时目录 MUST 对该用户可写。
- 门户 MUST 在 Kubernetes 中继承 `runAsNonRoot: true`、`runAsUser: 999`、`runAsGroup: 999`，MUST NOT 用 root 覆盖 `podSecurityContext`。
- Compose 与 CI MUST 能验证镜像实际运行用户不是 root。

#### Scenario: 门户容器以非 root 启动

- **WHEN** 以镜像默认用户启动门户容器并访问 HTTPS 健康地址
- **THEN** 进程 UID/GID 为 999
- **AND** nginx 主进程与 worker 均不以 root 运行

#### Scenario: 镜像默认用户校验失败即阻断

- **WHEN** 任一运行期镜像以 root（UID 0）运行
- **THEN** 镜像门禁失败并指出该镜像
- **AND** 该变更不得合并

### Requirement: 门户容器监听非特权端口

门户容器 SHALL 只监听大于 1024 的端口，由 Compose 与 Kubernetes Service 把对外端口映射到容器端口。

- `nginx.conf` MUST 监听 `8080`（HTTP 重定向）与 `8443`（HTTPS），MUST NOT 监听 `80` 或 `443`。
- Compose MUST 将宿主机 `80/443` 映射到容器 `8080/8443`，健康检查 MUST 访问 `https://127.0.0.1:8443/`。
- Kubernetes 门户 `containerPort` MUST 为 `8443`，Service MUST 保持端口 `443` 并指向 `targetPort: 8443`；探针与 NetworkPolicy MUST 使用容器端口 `8443`。
- 宿主机公开入口（Compose `80/443`、Kind Ingress `8443`）与门户 Service 端口 MUST 保持不变。

#### Scenario: 非特权端口承载门户

- **WHEN** 以非 root 用户启动门户容器并检查监听端口
- **THEN** 容器只监听 `8080` 与 `8443`
- **AND** HTTPS 探针访问 `8443` 成功

#### Scenario: 外部入口保持不变

- **WHEN** 经 Compose 宿主机 `https://localhost` 或 Kind Ingress `https://localhost:8443` 访问门户
- **THEN** 请求被映射到门户容器 `8443`
- **AND** 页面与 `/iboot/api/**` 代理行为不变
