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

- 业务镜像 MUST 由仓库内既有的后端构建模板产出。
- 镜像 MUST 在发布前装载进集群节点，节点 MUST 能从本地镜像启动 Pod。
- 集群组件镜像 MUST 在发布前可获取（镜像站或预载），发布过程 MUST NOT 依赖宿主机或节点无法访问的默认镜像仓库。
- 镜像未装载时，Pod MUST 以明确的拉取失败状态呈现，不得静默使用旧镜像。

#### Scenario: 无仓库环境完成发布

- **WHEN** 本机没有可推送的镜像仓库，执行镜像构建与装载后再发布
- **THEN** 网关与系统服务的 Pod 成功启动
- **AND** 节点不向外部仓库请求这两个镜像

#### Scenario: 镜像缺失明确失败

- **WHEN** 发布时节点上没有对应镜像
- **THEN** Pod 停留在拉取失败状态
- **AND** 事件中包含镜像名与失败原因

#### Scenario: Docker Hub 不可达时仍可发布

- **WHEN** 宿主机或集群节点无法直连 Docker Hub
- **THEN** 通过镜像站或预载仍能完成镜像准备与发布
- **AND** 前置检查明确报告缺失的镜像与使用的镜像源

### Requirement: 滚动升级零不可用

服务 SHALL 以多副本、就绪探针与滚动更新策略保证升级期间入口持续可用。

- 网关与系统服务 MUST 至少运行两个副本，并配置就绪探针。
- 滚动更新 MUST 先启动新副本并就绪，再终止旧副本；MUST NOT 同时终止全部副本。
- PodDisruptionBudget MUST 保证主动驱逐时至少保留一个可用副本。
- 升级期间对健康端点的请求 MUST NOT 出现非 2xx 响应。

#### Scenario: 升级期间持续请求

- **WHEN** 对入口健康端点持续发送请求的同时替换服务镜像并发布
- **THEN** 升级完成且全部副本就绪
- **AND** 期间没有非 2xx 响应

#### Scenario: 主动驱逐保留可用副本

- **WHEN** 对运行中的服务执行节点排空或 Pod 驱逐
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
- 放行规则 MUST 只覆盖：集群 DNS、Ingress 到网关、网关到系统服务、Pod 到宿主机中间件端口。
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

Pod SHALL 通过显式主机别名访问宿主机上由 Compose 提供的中间件，并继续使用现有 mTLS 证书。

- 宿主中间件地址 MUST 使用证书已覆盖的主机名，MUST NOT 依赖关闭证书校验。
- 宿主回环端口 MUST NOT 绑定全部网卡；Pod 访问宿主回环 MUST 只经项目显式配置的最小通道（Docker Desktop 的主机名转发或原生 Docker 下的受限 relay）。
- 集群内的服务间调用 MUST 使用 Kubernetes Service 名称与 mTLS。
- 认证公钥、数据库、缓存、注册中心、检索、策略与链路后端 MUST 保持与原部署相同的 TLS 语义。

#### Scenario: 系统服务连接宿主中间件

- **WHEN** 系统服务 Pod 启动并连接宿主机的 MySQL、Redis 与 Nacos
- **THEN** TLS 握手与客户端证书校验通过
- **AND** 就绪探针转为成功

#### Scenario: 宿主端口不扩大暴露面

- **WHEN** 检查宿主机监听地址
- **THEN** 中间件端口仍只绑定回环
- **AND** 只有项目配置的最小通道可以访问被放行的端口

### Requirement: Ingress 提供 HTTPS 入口

集群 SHALL 通过 Ingress 在宿主机暴露唯一的 HTTPS 入口，并保持到网关的 mTLS。

- Ingress MUST 使用本地 CA 签发的证书终止外部 TLS。
- Ingress 到网关 MUST 使用 HTTPS 并出示客户端证书，网关 MUST 继续要求客户端证书。
- 宿主机入口端口 MUST 避开既有 Compose 门户占用的 80/443。

#### Scenario: 经 Ingress 访问网关健康端点

- **WHEN** 使用本地 CA 校验并携带门户客户端证书访问宿主机入口的健康端点
- **THEN** 返回 2xx
- **AND** 网关日志显示请求来自 Ingress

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
