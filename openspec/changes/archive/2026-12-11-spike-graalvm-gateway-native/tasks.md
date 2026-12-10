# Tasks

## 1. 基线与构建入口

- [x] 1.1 记录 JVM 网关基线：同一 `local` profile、同一证书目录启动 JVM 网关，采样 5 次冷启动到 `/actuator/health` 200 的时间、空闲 60s 的 `VmRSS`、jar 大小；把原始数据写入 `scripts/regress/.tmp/native-gateway/` 下的临时文件，确认 5 组数据可重复
- [x] 1.2 在 `iboot-gateway/pom.xml` 声明 `native-maven-plugin`（版本由 Boot 4.0.3 管理），确认 `mvn -DskipTests install -pl iboot-gateway -am` 仍通过，默认 `mvn package` 不触发 native 构建
- [x] 1.3 执行 `mvn -Pnative -pl iboot-gateway -DskipTests native:compile`，确认产出 `iboot-gateway/target/iboot-gateway`；若构建失败，记录 AOT / native-image 日志中的缺失类与反射项
- [x] 1.4 新增 `scripts/native-gateway.sh` 的 `build` 子命令，封装依赖安装与 `native:compile`；从干净的 gateway 模块重跑一次，确认脚本可重复产出 binary

## 2. A 类核心 smoke

- [x] 2.1 用 `scripts/native-gateway.sh run` 以 `local` profile、`IBOOT_TLS_CERT_DIR=docker/certs` 启动 binary，确认 `/actuator/health` 返回 200；若失败，按 D4 先关闭 Sentinel 的 eager / Nacos datasource 再试
- [x] 2.2 停止占用 8088 的 JVM 网关，经 HTTPS + 门户客户端证书请求 `/api/user/list`，确认响应与 JVM 网关一致（同状态码、同 JSON 结构）
- [x] 2.3 确认响应包含 32 位十六进制 `X-Trace-Id`，且 `/actuator/prometheus` 返回 `http_server_requests` 或网关指标
- [x] 2.4 向 native 进程发送 SIGTERM，确认在限定时间内退出且无残留监听端口
- [x] 2.5 仅在 1.3 / 2.1 出现缺失反射时，补最小 `RuntimeHints`（类级 Javadoc 按项目规范），重新构建并重复 2.1–2.3；若无需 hints，在报告中记录「零自定义 hints」
- [x] 2.6 在 `docs/zh/spike/graalvm-gateway-spike-report.md` 写入 A 类 smoke 结果与限制，确认每条 A 类判据都有「通过 / 失败 + 证据」

## 3. B 类门禁

- [x] 3.1 打开 Sentinel 真实配置（Nacos 规则源），尝试触发一次路由限流，确认返回 429；失败时记录失败阶段（AOT / 启动 / 规则加载 / 运行期）与日志
- [x] 3.2 切到 `nacos` profile，确认至少一条 `lb://` 路由可解析并转发；失败时记录发现、负载均衡或 TLS 的具体错误
- [x] 3.3 打开 Kafka 日志 appender，确认日志可投递并在 Elasticsearch 按 traceId 查到；失败时记录 encoder / appender 的反射或连接错误
- [x] 3.4 把三个门禁的结论写入 spike 报告的功能矩阵，明确「通过 / 限制 / 不支持」以及是否影响转正

## 4. Native 运行镜像

- [x] 4.1 新增 `docker/Dockerfile.gateway-native`：从 Docker Hub 官方基础镜像复制 binary，创建非 root 用户，暴露 8088，配置健康检查；`docker build` 成功
- [x] 4.2 对 binary 执行 `ldd`，确认运行镜像包含所需动态库；缺库时在 Dockerfile 中补最小包，重新构建后 `docker run` 健康检查通过
- [x] 4.3 在镜像内确认进程以非 root 运行（`id` 或 `ps`），记录镜像大小
- [x] 4.4 在 `docs/zh|en/08-部署指南.md` 与 `docker/README.md` / `README.en.md` 增加 native 实验镜像的构建与运行说明，运行 `bash scripts/check-docs-i18n.sh` 确认通过

## 5. 测量、报告与决策

- [x] 5.1 实现 `scripts/native-gateway.sh measure`：对 JVM 与 native 各跑 5 次，输出冷启动、空闲 `VmRSS`、1000 请求后 `VmRSS`、binary / image 大小的对比表；连续执行两次，确认格式与数据稳定
- [x] 5.2 在同一环境、同一 profile / 证书 / 开关、同一容器资源限制下完成 JVM 与 native 对比，并补一次轻量延迟 sanity check；把原始数据与中位数写入报告
- [x] 5.3 完成 `docs/zh|en/spike/graalvm-gateway-spike-report.md`：版本事实、构建/运行命令、A 类判据、B 类功能矩阵、测量表、限制、Go / Conditional / No-Go 结论与复现步骤
- [x] 5.4 更新 `docs/zh|en/spike/README.md` 索引、`docs/zh|en/23-微服务底座操作指南.md` 的 native 实验小节、`ROADMAP.md` 的 C8 状态与 §2 成熟度（结论需要时补 §12 决策记录）
- [x] 5.5 运行 `bash scripts/check-docs-i18n.sh` 与 `openspec validate spike-graalvm-gateway-native --strict`，确认无失败项
- [x] 5.6 根据测量与门禁结果给出结论：A 类失败 → No-Go；A 类通过但 B 类有失败项 → Conditional，native 不转正；A/B 均通过 → Go，记录后续产品化变更的边界

## Workflow follow-up

- 按项目评审要求归档本变更；若结论为 Go，另起变更把 native 镜像接入发布路径并更新相关规格。
- 合并后确认默认 `mvn package`、Compose、Helm 与全栈回归不受影响。
