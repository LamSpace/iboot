# Design

## Context

- 目标服务是 `iboot-gateway`：WebFlux + Spring Cloud Gateway，默认 `local` profile 使用静态路由，`nacos` profile 使用 `lb://` 发现；服务端与上游均启用 TLS/mTLS。
- 网关依赖 `iboot-service-authz`（普通 WebFilter）、`iboot-sentinel`（Micrometer 桥接）与 `iboot-logging`（Kafka appender）；另有 TraceId 回显、Sentinel 限流与 `/actuator/prometheus`。
- 仓库没有 AOT / native 配置。Boot 4.0.3 的 starter parent 提供 `native` profile（AOT 处理与 reachability metadata），本机已装 GraalVM 25.0.3 + native-image。
- 本地依赖实测：`nacos-client` / `spring-cloud-starter-alibaba-nacos-discovery` 自带 `META-INF/native-image`；`spring-cloud-gateway-server-webflux` 带 `META-INF/spring/aot.factories`；Sentinel 三件套、logback / logstash encoder / kafka-clients 的 jar 内没有 native 元数据。
- 现有 `api-gateway` 规格要求运行期限流规则可调、配置中心为权威来源；`container-deployment` 规格要求部署镜像的基础镜像来自 Docker Hub 官方仓库。这两条约束决定了本 spike 的边界：native 先作为实验路径，不替换默认网关，也不把 GraalVM builder 引入部署镜像链。

## Goals / Non-Goals

**Goals:**

- 产出可启动的 gateway native binary 与最小运行镜像，并完成 A 类核心判据。
- 用同一环境下的 JVM 基线对照，给出冷启动、`VmRSS`、binary / image 大小的可复现数据。
- 记录 Sentinel、Nacos discovery、Kafka appender 三个门禁的兼容性结论，作为后续是否转正的依据。
- 保持默认 `mvn package`、Compose、Helm 与回归链路不变。

**Non-Goals:**

- 不切换默认部署路径，不把 native 网关放进 Compose/Helm。
- 不做全服务 native，不替代 C1 镜像工程。
- 不在本次接入 CI 流水线（留给 C1/C5）。
- 不修改 `api-gateway` / `container-deployment` 规格；需要转正时另起变更。
- 不为 native 预先堆反射提示；只在实际构建或启动失败时补最小 hints。

## Decisions

### D1. 先做 spike，native 作为显式 profile，而不是默认构建

理由：C8 的验收是「镜像可启动 + 数据」，不是「替换默认网关」。native 目前仍有 Sentinel、日志编码等未知项；默认构建必须保持可重复、可回滚。

替代方案：直接产品化（拒绝：会把未知项带入默认部署，且可能违反现有网关规格）；只写报告不留代码（拒绝：镜像与数据无法复现）。

### D2. 在宿主机 / CI 用 GraalVM 25 编译，运行镜像使用 Docker Hub 基础镜像

理由：`container-deployment` 要求构建阶段与运行期镜像的基础镜像来自 Docker Hub 官方仓库；`ghcr.io/graalvm` builder 会破坏该约束。宿主机 / CI 使用 `graalvm/setup-graalvm` 或本机 SDKMAN 的 GraalVM 25，不进入部署镜像链。

替代方案：多阶段 Dockerfile 使用 GraalVM builder（拒绝：需要先改部署规格；留到转正时评估）；使用 `spring-boot:build-image` / Paketo（拒绝：依赖 buildpack 网络与额外 builder 镜像，本地复现成本高）。

运行期基础镜像优先 `debian:bookworm-slim`（Docker Hub 官方、glibc 完整）；构建后先 `ldd` 检查动态库，缺库再补最小包。镜像非 root 运行，带健康检查。

### D3. 判据分 A / B 两层

**A 类（必须通过，决定 C8 是否完成）**

- `mvn -Pnative` 构建成功，产出 `iboot-gateway/target/iboot-gateway`。
- binary 启动；最小镜像启动；进程非 root。
- `local` profile 静态路由可用：经 HTTPS + 客户端证书访问 `/api/user/list`，结果与 JVM 网关一致。
- `X-Trace-Id` 为 32 位十六进制；`/actuator/prometheus` 可抓取。
- SIGTERM 优雅退出。

**B 类（只记录，不阻塞 C8 完成）**

- Sentinel 路由级限流（规则可调整，触发 429）。
- `nacos` profile 的服务发现与 `lb://` 路由。
- Kafka 日志 appender 与集中日志落库。

B 类失败时，报告明确写「native 不满足当前网关规格，不转正」；C8 仍以 A 类完成判定。

### D4. 门禁按「先断依赖、再逐项打开」的顺序验证

先关掉 Sentinel 与 Nacos 相关自动配置，确认 native 的反射与基础链路没有问题；然后逐项打开：

1. `spring.cloud.nacos.discovery.enabled=false`（`local` profile 已默认关闭）
2. `spring.cloud.sentinel.eager=false`，清空 `spring.cloud.sentinel.datasource.flow.nacos.data-id`
3. 核心 smoke 通过后，再打开 Sentinel（真实 Nacos 规则源）
4. 再切 `nacos` profile 验证发现与 `lb://`
5. 最后打开 Kafka appender

每一步只改一个变量，失败时记录是反射、SPI、网络还是配置问题。

### D5. 构建与测量入口统一到一个脚本

`scripts/native-gateway.sh`：

- `build`：`mvn -DskipTests install -pl iboot-gateway -am`，再在 gateway 模块执行 `mvn -Pnative -DskipTests native:compile`（避免对其它模块触发 native 构建）。
- `run`：以 `local` profile、`IBOOT_TLS_CERT_DIR=docker/certs` 启动 binary；先停掉占用 8088 的 JVM 网关。
- `measure`：对 JVM 与 native 各跑 5 次，记录启动到 `/actuator/health` 首次 200 的时间、空闲 60s 的 `VmRSS`、1000 次请求后的 `VmRSS`、binary / image 大小；输出可直接粘贴到报告的表。

脚本只用于 spike 复现，不进入默认启动流程。

### D6. 测量必须在同一环境、同一开关下

JVM 与 native 使用同一 profile、同一证书目录、同一 tracing / Kafka / Sentinel 开关与同一容器资源限制；分别跑 5 次取中位数，报告同时给出范围。否则内存与启动时间不可比。

### D7. 文档以 spike 报告为主，操作指南只保留可复现路径

报告放在 `docs/{zh,en}/spike/graalvm-gateway-spike-report.md`，登记到 spike 索引；`docs/{zh,en}/23` 只增加「native 实验路径」小节与限制，不改变默认启动说明。ROADMAP 更新 C8 状态与结论，必要时补 §12 决策记录。所有中英文文档按双语锁检查。

## Risks / Trade-offs

- **Sentinel 缺 native 元数据** → 先关闭并跑通 A 类；再尝试 reachability metadata / 最小 hints。若仍失败，记录为「不转正」的门禁结论，不阻塞 C8。
- **logback / logstash / kafka-clients 反射缺失** → 先只跑控制台日志；Kafka appender 作为 B 类门禁单独尝试；必要时为 appender / encoder 补最小反射注册。
- **Nacos discovery 虽有 native 元数据，但动态配置/HTTP 仍可能失败** → 单独用 `nacos` profile 验证，不与核心 smoke 混在一起。
- **native 内存收益可能小于预期，且失去 JIT 峰值吞吐** → 报告只陈述实测数据，不预设结论；网关是 I/O 密集型，但仍需给出延迟 sanity check。
- **构建慢、内存占用高** → 只对 gateway 执行 native 构建；`-march=compatibility` 保证跨机器可运行；构建失败时保留 AOT / native-image 日志。
- **运行镜像缺动态库** → 构建后执行 `ldd`，缺库才在 Docker Hub 基础镜像中补最小包；不接受 `latest` 标签。
- **误把 spike 当成默认部署** → 本变更不改 Compose/Helm/CI；转正必须另起变更并更新相关规格。

## Migration Plan

- 本变更不改变运行期行为：合并后默认构建、Compose、Helm、回归链路保持原样；回滚只需删除 native profile、脚本、Dockerfile 与报告。
- 若 spike 结论为 Go：另起变更，把 native 镜像接入发布路径、补 CI 与部署规格；若为 Conditional / No-Go：保留报告与可选 profile，不切换默认网关。

## Open Questions

（无。A 类判据与 B 类门禁的处理方式已确定；构建与测量的具体失败项在 spike 执行中按 D4 顺序定位。）
