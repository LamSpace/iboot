# ci-delivery-gates Specification

## Purpose

定义持续集成中的镜像与部署清单交付门禁：在合并前验证运行期镜像可构建且以非 root 运行，并验证 Helm chart 与 Helmfile 全栈清单可正确渲染且满足门户非 root 与端口约束。

## Requirements

### Requirement: PR 镜像构建门禁

持续集成 SHALL 在影响镜像或部署清单的拉取请求中构建共享后端 builder、全部后端运行期镜像与门户镜像，并校验运行期用户。

- 工作流 MUST 由拉取请求与手动触发；影响镜像构建的目录或文件变化时 MUST 运行。
- 构建 MUST 使用仓库内 `docker/Dockerfile.backend-builder`、`docker/Dockerfile.backend` 与 `iboot-portal/Dockerfile`，MUST NOT 依赖 ACR、外部私有仓库或真实业务凭据。
- 每个运行期镜像 MUST 在构建后实际运行并验证 UID 不为 0；任一镜像构建失败或为 root 时 MUST 以非零状态失败并指出镜像名。

#### Scenario: 全部镜像构建并通过非 root 校验

- **WHEN** 拉取请求修改了镜像构建相关文件并触发工作流
- **THEN** 共享 builder、全部后端运行期镜像与门户镜像构建成功
- **AND** 每个运行期镜像的校验步骤确认实际运行 UID 不为 0

#### Scenario: 镜像构建或非 root 校验失败

- **WHEN** 某个模块镜像构建失败或以 root 用户运行
- **THEN** 工作流以非零状态结束
- **AND** 日志指出失败的模块或镜像

### Requirement: PR Helm 清单渲染门禁

持续集成 SHALL 在拉取请求中使用固定版本工具渲染全部 Helm 清单并校验关键结构，不依赖真实集群与真实密钥。

- 工作流 MUST 使用固定版本的 Helm 与 Helmfile（`v4.3.3` / `v1.9.0`）。
- 渲染前 MUST 用仓库内示例或无敏感内容的占位 values 补齐被忽略的本地生成文件，MUST NOT 引入真实口令、私钥或证书。
- 门禁 MUST 执行 `helm lint` 与 `helmfile -f k8s/helmfile.yaml template`，并断言全部 11 个 release 的 Deployment/Service 可渲染、门户 Deployment 为非 root 且容器端口为 `8443`、门户 Service 为 `443 → 8443`、存在且仅存在门户 Ingress。
- chart 语法错误、模板渲染失败或结构断言失败 MUST 使工作流以非零状态结束。

#### Scenario: 全部清单渲染通过

- **WHEN** 拉取请求修改了 chart、values 或部署脚本并触发清单门禁
- **THEN** `helm lint` 与 `helmfile template` 成功
- **AND** 11 个 release 的清单满足门户非 root、端口与 Ingress 断言

#### Scenario: 渲染或结构断言失败

- **WHEN** chart 存在语法错误、模板渲染失败或门户安全上下文/端口不符合约束
- **THEN** 门禁以非零状态结束
- **AND** 输出指出失败的 chart、release 或断言项

### Requirement: PR 清单门禁覆盖 QPS HPA 与监控组件

持续集成 SHALL 在 Helm 清单门禁中校验自定义 QPS 指标 HPA 与 Kind 监控组件清单的结构，不依赖真实集群与真实凭据。

- 工作流 MUST 断言渲染结果中 `iboot-gateway` 与 `iboot-system` 的 HPA 同时包含 CPU 资源指标与 `http_requests_per_second` 自定义指标，`iboot-portal` 与 `iboot-auth` 仅保留 CPU 指标。
- 工作流 MUST 解析 Kind 监控组件清单并断言包含 Namespace、Prometheus 与 Prometheus Adapter 的 Deployment/Service、自定义指标 APIService 等关键资源；监控工作负载 MUST 声明非 root 安全上下文。
- 渲染或解析失败、关键资源缺失、HPA 指标缺失或监控工作负载以 root 运行时 MUST 使门禁以非零状态结束并指出失败项。
- 门禁 MUST NOT 连接真实 Kubernetes 集群，也 MUST NOT 依赖真实证书、口令或监控外网。

#### Scenario: 清单与监控组件校验通过

- **WHEN** 拉取请求修改了 chart、values 或 Kind 监控组件清单并触发工作流
- **THEN** Helm lint、Helmfile 模板渲染与监控组件 YAML 解析成功
- **AND** QPS HPA 指标与监控组件结构断言全部通过

#### Scenario: QPS 指标或监控组件缺失

- **WHEN** 渲染结果缺少网关或系统的 QPS 指标，或监控组件清单缺少关键资源或声明 root 用户
- **THEN** 门禁以非零状态结束
- **AND** 输出指出失败的断言项或清单
