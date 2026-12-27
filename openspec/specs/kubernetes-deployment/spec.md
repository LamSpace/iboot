# kubernetes-deployment Specification

## Purpose

定义本地 Kind 集群上的声明式部署行为：统一的发布入口、镜像装载、滚动升级、自愈、网络策略、宿主机中间件连通与密钥管理，使 Cloud Native 的验收判据可以在本机重复验证。

## Requirements

### Requirement: 发布可重复执行

部署 SHALL 以单一命令完成 Kubernetes 资源的期望状态同步，重复执行不得产生漂移或破坏已有工作负载。

- 同步命令 MUST 在已部署环境再次执行时成功结束。
- 重复执行 MUST NOT 重建无需变更的 Pod、Service、ConfigMap 或 Secret。
- 任一资源应用失败时，命令 MUST 返回非零状态并指出失败的 release 与资源。

#### Scenario: 连续两次同步

- **WHEN** 在同一集群连续执行两次发布命令
- **THEN** 两次都成功结束
- **AND** 第二次不重建已经就绪的 Pod

#### Scenario: 资源应用失败可定位

- **WHEN** 某个 release 的清单包含非法字段
- **THEN** 发布命令以非零状态结束
- **AND** 输出中能看到失败的 release 与资源名

### Requirement: 镜像装载不依赖镜像仓库

集群 SHALL 直接使用本地构建的业务镜像，使本地验证不需要私有或公共镜像仓库。

- 后端服务镜像 MUST 由仓库内既有的共享后端构建模板产出，门户镜像 MUST 由门户 Dockerfile 产出。
- 镜像 MUST 在发布前装载进集群节点，节点 MUST 能从本地镜像启动 Pod。
- 集群组件镜像 MUST 在发布前可获取（镜像站或预载），发布过程 MUST NOT 依赖宿主机或节点无法访问的默认镜像仓库。
- 镜像未装载时，Pod MUST 以明确的拉取失败状态呈现，不得静默使用旧镜像。

#### Scenario: 无仓库环境完成发布

- **WHEN** 本机没有可推送的镜像仓库，执行镜像构建与装载后再发布
- **THEN** 全部后端服务、运维控制台与门户的 Pod 成功启动
- **AND** 节点不向外部仓库请求这些镜像

#### Scenario: 镜像缺失明确失败

- **WHEN** 发布时节点上没有对应镜像
- **THEN** Pod 停留在拉取失败状态
- **AND** 事件中包含镜像名与失败原因

#### Scenario: Docker Hub 不可达时仍可发布

- **WHEN** 宿主机或集群节点无法直连 Docker Hub
- **THEN** 通过镜像站或预载仍能完成镜像准备与发布
- **AND** 前置检查明确报告缺失的镜像与使用的镜像源

### Requirement: 滚动升级零不可用

入口与登录链 SHALL 以多副本、就绪探针与滚动更新策略保证升级期间入口持续可用；其余服务 SHALL 至少保留一个就绪副本完成滚动替换。

- 门户、网关、系统与认证服务 MUST 至少运行两个副本，并配置就绪探针。
- 其余业务服务与运维控制台 MUST 至少运行一个副本，并配置就绪探针。
- 滚动更新 MUST 先启动新副本并就绪，再终止旧副本；MUST NOT 同时终止全部多副本服务的副本。
- 多副本服务的 PodDisruptionBudget MUST 保证主动驱逐时至少保留一个可用副本。
- 入口与登录链升级期间对健康端点的请求 MUST NOT 出现非 2xx 响应。

#### Scenario: 升级期间持续请求

- **WHEN** 对入口健康端点持续发送请求的同时替换入口链服务镜像并发布
- **THEN** 升级完成且全部副本就绪
- **AND** 期间没有非 2xx 响应

#### Scenario: 主动驱逐保留可用副本

- **WHEN** 对运行中的多副本服务执行节点排空或 Pod 驱逐
- **THEN** PDB 阻止同时驱逐全部副本
- **AND** 服务保持至少一个就绪副本

### Requirement: 工作负载自愈

运行中的工作负载 SHALL 由控制器自动恢复，不依赖人工重启。

- 删除任一业务 Pod 后，控制器 MUST 自动创建替代 Pod。
- 替代 Pod MUST 通过就绪探针后重新接收流量。
- 自愈 MUST NOT 依赖发布命令的再次执行。

#### Scenario: 删除 Pod 后自动恢复

- **WHEN** 删除一个正在运行的网关或系统服务 Pod
- **THEN** 控制器自动创建新 Pod
- **AND** 新 Pod 就绪后入口请求正常返回

### Requirement: 命名空间网络默认拒绝

业务命名空间 SHALL 默认拒绝入站与出站流量，只放行显式声明的最小集合。

- 默认策略 MUST 拒绝命名空间内所有 Pod 的入站与出站流量。
- 放行规则 MUST 只放行显式声明的必要边：集群 DNS、各服务按调用图的最小服务间边，以及 Pod 到宿主机中间件端口；具体边表见「服务间调用最小放行」。
- 未被放行的 Pod 访问服务端口时，连接 MUST 被拒绝。

#### Scenario: 未授权调用被拒绝

- **WHEN** 命名空间内一个未获得放行规则的 Pod 访问系统服务端口
- **THEN** 连接被拒绝或超时
- **AND** 系统服务不返回业务响应

#### Scenario: 网关到系统服务放行

- **WHEN** 网关 Pod 访问系统服务端口
- **THEN** 连接建立
- **AND** 系统服务按既有身份与授权规则处理请求

### Requirement: 宿主机中间件保持 TLS 连通

全部业务 Pod SHALL 通过显式主机别名访问宿主机上由 Compose 提供的中间件，并继续使用现有 mTLS 证书。

- 宿主中间件地址 MUST 使用证书已覆盖的主机名，MUST NOT 依赖关闭证书校验。
- 宿主回环端口 MUST NOT 绑定全部网卡；Pod 访问宿主回环 MUST 只经项目显式配置的最小通道（Docker Desktop 的主机名转发或原生 Docker 下的受限 relay）。
- 集群内的服务间调用 MUST 使用 Kubernetes Service 名称与 mTLS。
- 认证公钥、数据库、缓存、注册中心、检索、对象存储、消息队列、事务协调、策略与链路后端 MUST 保持与原部署相同的 TLS 语义。

#### Scenario: 系统服务连接宿主中间件

- **WHEN** 系统服务 Pod 启动并连接宿主机的 MySQL、Redis 与 Nacos
- **THEN** TLS 握手与客户端证书校验通过
- **AND** 就绪探针转为成功

#### Scenario: 业务服务连接宿主中间件

- **WHEN** 其余业务服务 Pod 启动并连接各自使用的宿主中间件
- **THEN** TLS 握手与客户端证书校验通过
- **AND** 就绪探针转为成功

#### Scenario: 宿主端口不扩大暴露面

- **WHEN** 检查宿主机监听地址
- **THEN** 中间件端口仍只绑定回环
- **AND** 只有项目配置的最小通道可以访问被放行的端口

### Requirement: Ingress 提供 HTTPS 入口

集群 SHALL 通过 Ingress 在宿主机暴露唯一的 HTTPS 入口到门户，并由门户保持到网关、系统与运维控制台的 mTLS。

- Ingress MUST 使用本地 CA 签发的证书终止外部 TLS。
- Ingress 到门户 MUST 使用 HTTPS 并校验门户证书；门户 MUST 作为唯一公开入口。
- 门户到网关、系统与运维控制台 MUST 使用 HTTPS 并出示门户客户端证书。
- 宿主机入口端口 MUST 避开既有 Compose 门户占用的 80/443。

#### Scenario: 经 Ingress 访问网关健康端点

- **WHEN** 使用本地 CA 校验访问宿主机入口，经门户代理请求网关业务端点
- **THEN** 请求到达网关，网关校验门户客户端证书
- **AND** 返回非 5xx

#### Scenario: 经 Ingress 访问门户入口

- **WHEN** 使用本地 CA 校验访问宿主机入口的 `/`
- **THEN** 返回门户静态页面
- **AND** 经入口访问 `/iboot/api/**` 由门户代理到网关

#### Scenario: 经门户访问系统服务

- **WHEN** 经门户访问网关与系统服务路径
- **THEN** 门户以客户端证书建立 mTLS 连接
- **AND** 目标服务按既有身份与授权规则处理请求

### Requirement: 密钥不进入版本库

部署凭据 SHALL 只存在于未跟踪的本地文件或集群 Secret 中。

- 仓库内的 values MUST 只包含占位符或引用，MUST NOT 包含真实口令、令牌或私钥。
- 凭据文件 MUST 被 `.gitignore` 覆盖，并由本地生成步骤产出。
- Pod MUST 通过 Secret 或环境变量获得凭据，MUST NOT 从镜像层读取。

#### Scenario: 干净检出不含凭据

- **WHEN** 在干净检出中搜索部署目录
- **THEN** 找不到真实密码、令牌或私钥
- **AND** 发布前必须先生成本地凭据文件

### Requirement: 不改变默认部署路径

Kubernetes 部署 SHALL 是显式启用的可选路径，不改变现有本地开发与 Compose 全量部署的行为。

- 未执行集群脚本时，`dev-init.sh` 与 Compose 命令 MUST 保持原有行为。
- Kubernetes 资源 MUST NOT 修改宿主机端口发布、Compose 编排或业务代码。
- 清理集群 MUST 只删除 Kind 集群与本地凭据文件，MUST NOT 删除 Compose 数据卷。

#### Scenario: 不启用集群时默认路径可用

- **WHEN** 从未创建 Kind 集群
- **THEN** `dev-init.sh` 与 Compose 全量部署仍可正常启动
- **AND** 不出现对 Kubernetes 的依赖

#### Scenario: 清理集群不影响 Compose

- **WHEN** 执行集群销毁脚本
- **THEN** Kind 集群被删除
- **AND** Compose 容器、数据卷与证书目录保持不变

### Requirement: 全栈服务覆盖

集群 SHALL 通过单一发布入口部署全部业务服务、网关、运维控制台与门户，不再依赖宿主机上的业务进程。

- 八个业务服务、网关、运维控制台与门户 MUST 均在 `iboot-dev` 命名空间中由 Helmfile 发布。
- 每个部署单元的镜像 MUST 由本地构建并装载进节点，不依赖镜像仓库。
- 单次同步 MUST 按依赖顺序完成全部发布，重复执行幂等。
- 服务就绪后 MUST 以集群内 Service 名称互相访问，不把宿主业务端口作为运行依赖。

#### Scenario: 全栈一次发布

- **WHEN** 在 Kind 集群执行一次完整发布
- **THEN** 全部部署单元的 Pod 就绪
- **AND** 网关与内部调用的目标均为集群内 Service

#### Scenario: 宿主机不运行业务进程

- **WHEN** 全栈发布并就绪后停止宿主机开发模式业务进程
- **THEN** 经门户访问的业务链路仍可用
- **AND** 外部依赖只剩宿主机中间件

### Requirement: 网关路由使用集群内 Service

网关 SHALL 以集群内 Service 名称解析全部业务服务并保持服务间 mTLS，不把宿主业务端口作为路由目标。

- 网关到各业务服务的路由 MUST 使用 `https://iboot-<service>:<port>` 形式。
- 网关与下游服务 MUST 继续使用现有服务证书校验对端身份。
- 服务校验令牌时使用的公钥集 MUST 指向集群内的认证服务。
- 网关路由配置 MUST NOT 引用 `host.docker.internal` 的 808x 业务端口。

#### Scenario: 静态路由指向集群 Service

- **WHEN** 检查网关的静态路由配置
- **THEN** 除宿主机中间件外所有路由目标均为 `iboot-<service>` Service
- **AND** 不存在指向宿主机 808x 的业务路由

#### Scenario: 服务拉取认证公钥集

- **WHEN** 下游服务验证令牌并拉取公钥集
- **THEN** 请求发往集群内 `iboot-auth` Service
- **AND** mTLS 与既有授权规则生效

### Requirement: 门户作为唯一公开入口

门户 SHALL 成为集群唯一对外入口，提供静态页面并把 API、OIDC 与运维控制台路径代理到集群内服务。

- 门户 MUST 挂载门户证书与本地 CA，并按现有 nginx 配置代理网关、系统与运维控制台。
- 门户代理 MUST 出示门户客户端证书并校验上游证书。
- 网关 MUST NOT 单独暴露公开 Ingress。
- 门户 MUST 在网关、系统与运维控制台 Service 存在后启动。

#### Scenario: 门户承载页面与接口路径

- **WHEN** 经宿主机入口访问 `/` 与 `/iboot/api/**`
- **THEN** `/` 返回门户静态页面
- **AND** `/iboot/api/**` 经门户到网关并转发到对应服务

#### Scenario: 门户健康就绪

- **WHEN** 检查门户 Pod 就绪状态
- **THEN** 探针通过本地 CA 校验门户 HTTPS 响应
- **AND** 门户在依赖服务就绪后处于 Ready

### Requirement: 服务间调用最小放行

命名空间网络策略 SHALL 按实际调用图只放行必要的服务到服务与服务到宿主中间件连接。

- 默认拒绝策略 MUST 继续覆盖整个命名空间。
- 服务间放行 MUST 只覆盖：Ingress 到门户、门户到网关/系统/运维控制台、网关到各业务服务、各服务到认证服务、AI 到系统/调度/工作流/监控、文件到系统、调度到系统与 AI、工作流到系统与 AI、监控到系统。
- 未被放行的同命名空间 Pod 访问业务端口 MUST 被拒绝。
- 每个服务访问宿主中间件的放行端口 MUST 只包含其实际使用的中间件端口。

#### Scenario: 非调用边被拒绝

- **WHEN** 一个服务 Pod 访问不在其调用边内的其他业务服务端口
- **THEN** 连接被拒绝
- **AND** 目标服务不返回业务响应

#### Scenario: 必要调用边放行

- **WHEN** 门户访问网关、或网关访问任一业务服务、或 AI 访问系统内部工具端点
- **THEN** 连接建立并按 mTLS 身份继续鉴权

### Requirement: 认证签名密钥多副本一致

认证服务 SHALL 在多个副本与重启前后使用同一份签名密钥，使任意副本签发的令牌可被全部下游接受。

- 签名密钥 MUST 在认证服务启动前存在并挂载为只读文件，MUST NOT 由各副本各自生成。
- 删除认证 Pod 或滚动升级后，公钥集中的 `kid` MUST 保持不变。
- 多个认证副本提供公钥集时，签发密钥 MUST 一致。
- 签名密钥 MUST NOT 写入版本库，生成与轮换由本地凭据步骤完成。

#### Scenario: 认证副本共享密钥

- **WHEN** 两个认证副本同时运行并分别提供公钥集
- **THEN** 两者的密钥一致
- **AND** 任一副本签发的令牌可被其他服务验证

#### Scenario: 认证 Pod 重建后密钥不变

- **WHEN** 删除一个认证 Pod
- **THEN** 新 Pod 使用同一份签名密钥
- **AND** 重启前签发的未过期令牌仍能通过验签

### Requirement: 多副本入口链弹性伸缩

集群 SHALL 为多副本入口链服务配置基于 CPU 利用率的水平自动伸缩，使负载升高时自动扩容、负载回落后回到最小副本数。

- 门户、网关、系统与认证服务 MUST 配置 HPA，`minReplicas` 不小于 2 且 `maxReplicas` 大于 `minReplicas`。
- 单副本服务 MUST NOT 启用 HPA，副本数保持配置值。
- HPA MUST 依赖就绪的 metrics-server 读取当前 CPU 利用率；指标不可用时 MUST 可观测到 `<unknown>` 而非静默按 0 处理。
- 扩容产生的新副本 MUST 通过就绪探针后才接收流量；扩容与缩容 MUST NOT 要求手工修改副本数。
- 负载停止并经过缩容稳定窗口后，副本数 MUST 回落到 `minReplicas`。

#### Scenario: 压测触发扩容

- **WHEN** 对入口链持续施压使其 CPU 利用率超过 HPA 目标
- **THEN** 对应服务副本数增加到 `minReplicas` 以上且不超过 `maxReplicas`
- **AND** 新增副本通过就绪探针后接收流量
- **AND** 期间入口请求没有非 2xx 响应

#### Scenario: 负载停止后缩容

- **WHEN** 压测停止并经过缩容稳定窗口
- **THEN** 对应服务副本数回落到 `minReplicas`
- **AND** 剩余副本全部就绪且入口请求正常

#### Scenario: 单副本服务不参与自动伸缩

- **WHEN** 检查单副本服务与 HPA 列表
- **THEN** 单副本服务没有启用的 HPA
- **AND** 其副本数保持配置值 1

### Requirement: 资源配额以实测为依据

入口链服务的 CPU 与内存配额 SHALL 以实测使用量为依据，并与 JVM 堆参数匹配，作为调度与 HPA 利用率计算的基准。

- 每个服务 MUST 声明 CPU 与内存的 requests 和 limits，且 limits MUST 不小于 requests。
- 内存 limits MUST 为 JVM 堆与堆外开销留出余量；requests MUST 覆盖稳态占用并可作为调度依据。
- HPA 目标利用率 MUST 相对声明的 CPU requests 计算。
- 调优前后的实测 CPU/内存数据与最终配额 MUST 记录在本地部署文档中。

#### Scenario: 配额声明完整

- **WHEN** 渲染任一服务的 Deployment 清单
- **THEN** 清单包含 CPU 与内存的 requests 和 limits
- **AND** limits 不小于 requests

#### Scenario: HPA 利用率基于 CPU requests

- **WHEN** 查看 HPA 当前指标与目标值
- **THEN** 当前利用率按声明的 CPU requests 计算
- **AND** 文档中的配额调整与实测数据一致

### Requirement: 集群内监控组件安装与抓取

Kind 本地集群 SHALL 安装 Prometheus 与 Prometheus Adapter，并通过 mTLS 抓取入口链指标。

- `scripts/kind-cluster.sh up` MUST 使用预载的固定版本镜像安装监控组件，工作负载 MUST 以非 root 运行且不暴露公开入口。
- Prometheus MUST 使用本地 CA 与 `prometheus` 客户端证书通过 HTTPS 抓取入口链 `/actuator/prometheus`；服务授权 MUST 接受 `prometheus` 调用方访问 `/actuator/**`，NetworkPolicy MUST 只放行必要路径。

#### Scenario: 集群监控组件就绪

- **WHEN** 执行 `scripts/kind-cluster.sh up` 并等待集群组件就绪
- **THEN** Prometheus 与 Prometheus Adapter Pod 就绪且没有公开入口
- **AND** `custom.metrics.k8s.io` API 可用

#### Scenario: 抓取入口链指标

- **WHEN** Prometheus 抓取 `iboot-gateway`、`iboot-system` 与 `iboot-auth` 的指标端点
- **THEN** 抓取目标为健康状态且请求通过 mTLS 与服务授权校验
- **AND** 未纳入抓取的业务服务或未授权调用方不能读取指标

### Requirement: 按 Pod QPS 自定义指标 API

集群自定义指标 API SHALL 按 Pod 暴露入口链请求速率，供 HPA 使用。

- Prometheus Adapter MUST 提供 `custom.metrics.k8s.io` API 与指标 `http_requests_per_second`，值来源于 HTTP 请求计数速率。
- 指标 MUST 仅对被放行的命名空间目标提供数据；组件或 API 不可用时 MUST 可观测，不得静默按 0 处理。

#### Scenario: 读取按 Pod QPS 指标

- **WHEN** 入口链有业务请求并查询自定义指标 API
- **THEN** 能按 Pod 读取非负的 `http_requests_per_second` 值
- **AND** 指标值随请求速率变化而不是恒定 0

#### Scenario: 指标管道异常可观测

- **WHEN** Prometheus 或 Prometheus Adapter 不可用
- **THEN** 集群组件状态或 HPA 指标状态显示异常或 `<unknown>`
- **AND** 不会将缺失指标静默当作 0 处理

### Requirement: 入口链按 QPS 自定义指标弹性伸缩

入口链 SHALL 在 CPU HPA 之外按自定义 QPS 指标扩缩容，使请求速率升高时自动扩容、负载回落后回到最小副本数。

- `iboot-gateway` 与 `iboot-system` 的 HPA MUST 同时声明 CPU 资源指标与 Pods 类型 `http_requests_per_second` 指标；`iboot-portal` 与 `iboot-auth` 保持 CPU HPA，单副本服务 MUST NOT 启用 HPA。
- QPS 目标值 MUST 以平均每 Pod 请求速率定义并可配置；HPA MUST 在 CPU 或 QPS 任一指标超过目标时按 Kubernetes 语义扩容，且副本数受 `minReplicas`/`maxReplicas` 约束。
- 扩容产生的新副本 MUST 通过就绪探针后才接收流量；扩缩容 MUST NOT 要求手工修改副本数。
- 负载停止并经过缩容稳定窗口后，副本数 MUST 回落到 `minReplicas`；扩容、峰值与缩容期间入口请求 MUST NOT 出现非 2xx 响应。

#### Scenario: HPA 同时声明 CPU 与 QPS 指标

- **WHEN** 检查 `iboot-gateway` 与 `iboot-system` 的 HPA 状态
- **THEN** `currentMetrics` 同时包含 CPU 利用率与 `http_requests_per_second` 自定义指标
- **AND** 两个指标均有可观测数值而非 `<unknown>`

#### Scenario: 压测触发 QPS 扩容

- **WHEN** 对入口链持续施压使 QPS 超过自定义指标目标
- **THEN** 对应服务副本数增加到 `minReplicas` 以上且不超过 `maxReplicas`
- **AND** 新增副本通过就绪探针后接收流量
- **AND** 期间入口请求没有非 2xx 响应

#### Scenario: 负载停止后缩容

- **WHEN** 压测停止并经过缩容稳定窗口
- **THEN** 副本数回落到 `minReplicas`
- **AND** 剩余副本全部就绪且入口请求正常

#### Scenario: 非目标服务不启用 QPS 指标

- **WHEN** 检查 `iboot-portal`、`iboot-auth` 与单副本服务的 HPA 定义
- **THEN** `iboot-portal` 与 `iboot-auth` 只有 CPU 资源指标
- **AND** 单副本服务没有启用 HPA 且副本数保持配置值
