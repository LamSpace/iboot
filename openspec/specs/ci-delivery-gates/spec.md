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
