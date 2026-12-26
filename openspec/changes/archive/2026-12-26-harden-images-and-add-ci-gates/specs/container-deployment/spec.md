# Spec Delta

## ADDED Requirements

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
