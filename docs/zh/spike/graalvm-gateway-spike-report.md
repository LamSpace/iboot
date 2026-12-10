# GraalVM 网关 Native Spike 报告（C8）

> 语言：[中文](./graalvm-gateway-spike-report.md) · [English](../../en/spike/graalvm-gateway-spike-report.md)

> **对应变更**：`openspec/changes/spike-graalvm-gateway-native`
> **执行日期**：2026-12-09
> **执行分支**：`feat/graalvm-gateway-native-spike`
> **环境**：Ubuntu 26.04 / JDK 25.0.3 / GraalVM 25.0.3 / Maven 3.9.16

## 1. 结论

**Conditional（有条件）：native binary 与实验镜像可以构建并启动，但 native 不满足当前网关规格，不转正。**

- **A 类**：标准 `mvn -Pnative native:compile` 在 GraalVM 25.0.3 上被两个依赖的 legacy 原生元数据触发
  NPE，**标准构建命令失败**；使用 `scripts/native-gateway.sh build` 的修补类路径后，binary 构建成功，
  启动、静态路由、TraceID、Prometheus 与 SIGTERM 均通过。
- **B 类**：Sentinel 路由限流、Nacos `lb://` 发现、Kafka 日志 appender 均失败；按设计 D3 记录为
  「不支持」，不阻塞 C8 完成，但 native 不转正。
- 按 D3 判定：A 类需 workaround 才成立、B 类失败 → **Conditional**。保持 native 为显式实验路径，
  默认构建、Compose 与 Helm 不变。

## 2. 版本事实

| 事实 | 值 |
|---|---|
| Spring Boot | 4.0.3 |
| JDK | 25.0.3 |
| GraalVM | Oracle GraalVM 25.0.3；CE 25.0.2 同样失败 |
| Maven | 3.9.16 |
| Spring Cloud Alibaba | 2025.1.0.0 |
| 构建主机 glibc | 2.43 |
| binary 尺寸 | 230820096 bytes |
| 实验镜像尺寸 | 439107740 bytes |
| 运行镜像基础 | `debian:bookworm-slim`（glibc 2.36） |

## 3. 构建与运行

### 3.1 标准构建失败

```bash
mvn -Pnative -pl iboot-gateway -DskipTests native:compile
```

失败点（Oracle 25.0.3 与 CE 25.0.2 均复现）：

- `spring-cloud-starter-alibaba-sentinel-2025.1.0.0.jar` 的 `META-INF/native-image/resource-config.json`：
  `excludes` 中的 `\Q...\E` 模式使 `LegacyResourceConfigurationParser` 在 `globRegistry` 为 `null` 时 NPE。
- `okhttp-jvm-5.2.1.jar` 的旧版数组格式 `resource-config.json` 同样触发解析缺陷。
- 这两个文件属于依赖 jar，`--exclude-config` 无法覆盖根级自动发现，因此标准命令不可用。

### 3.2 脚本 workaround

`scripts/native-gateway.sh build` 固化以下步骤：

1. `mvn install` 安装网关与依赖；
2. `native:compile` dry-run 获取插件生成的完整 native-image 参数；
3. 复制并删除两个 jar 中的坏元数据，替换进类路径；
4. 把 `target/spring-aot/main/classes` 与 `target/spring-aot/main/resources` 加入类路径；
5. 用修补后的类路径重放 native-image。

网关模块同时提供最小 native hints：

- `META-INF/native-image/com.iboot/iboot-gateway/resource-config.json`：包含 `iboot-tls.yml` 与
  `logback-spring.xml`；
- `META-INF/native-image/com.iboot/iboot-gateway/reflect-config.json`：注册 `com.sun.management.*`，
  修复 `/actuator/prometheus` 抓取时的反射失败；
- `native` profile 的 `buildArgs`：53 个 logback / fastjson2 类型构建期初始化、Netty HTTP/2 handler
  运行期初始化，以及 `-march=compatibility`。

### 3.3 运行

```bash
scripts/native-gateway.sh run local
scripts/native-gateway.sh run nacos
```

实验镜像：

```bash
scripts/native-gateway.sh build
docker build -f docker/Dockerfile.gateway-native -t iboot-gateway-native .
docker run --rm -p 8088:8088 -v "$PWD/docker/certs:/certs:ro" iboot-gateway-native
```

## 4. A 类判据

| 判据 | 结果 | 证据 |
|---|---|---|
| native 构建 | **标准失败 / workaround 通过** | 标准命令 NPE；脚本产出 230820096 bytes binary，耗时约 8 分钟 |
| binary 启动 | 通过 | 启动日志 `Started GatewayApplication in 0.45–0.51 seconds`，健康检查 200 |
| 镜像启动 / 非 root | 通过 | 容器 `uid=10001`，healthcheck healthy，镜像 439107740 bytes |
| 静态路由 `/api/user/list` | 通过 | HTTPS + 门户客户端证书返回 401，JSON 结构与 JVM 网关一致 |
| X-Trace-Id | 通过 | 响应头为 32 位十六进制，例如 `f3935bd6060eb438e74a9ce50a4b7b5d` |
| `/actuator/prometheus` | 通过 | 200，返回 31864 bytes，含 `http_server_requests` 指标 |
| SIGTERM 优雅退出 | 通过 | 端口 19 ms 释放，进程在 30 s 内退出，无残留监听 |
| 自定义 hints | 非零 | 2 个 JSON 配置 + native profile buildArgs |

## 5. B 类功能矩阵

| 门禁 | 结果 | 失败阶段 | 证据 |
|---|---|---|---|
| Sentinel 路由限流（Nacos 规则源） | **不支持** | 规则加载 | native 的 Nacos config client 未建立 9848 连接，`Gateway flow rules loaded: {}`；另外仓库当前 `rule-type: flow` 而非 `gw-flow`，JVM 网关也只加载进 `FlowRuleManager` |
| Nacos discovery / `lb://` | **不支持** | 运行期 | `NamedContextFactory.registerBeans` 报 `GenericApplicationContext must be an instance of AnnotationConfigRegistry`，`/api/user/list` 返回 500 |
| Kafka 日志 appender | **不支持** | 启动期 | `kafka-clients` 的 `ProducerConfig` 反射加载 `DefaultJwtRetriever` 失败，开启 appender 后应用无法启动 |

三个门禁均影响转正：native 不满足当前网关的治理与日志规格。

## 6. 测量

测量方法：`scripts/native-gateway.sh measure`，JVM 与 native 各 5 次，使用同一 `local` profile、
同一证书目录与同一 Nacos 客户端参数；每次启动到 `/actuator/health` 首次 200，空闲 60 s 后读取
`VmRSS`，再发送 1000 次健康检查请求后再次读取 `VmRSS`；连续执行两轮。

| 轮次 | 运行时 | 冷启动 ms（中位数／范围） | 空闲 60s VmRSS KB（中位数／范围） | 1000 请求后 VmRSS KB（中位数／范围） | 体积 bytes |
|---|---|---|---|---|---|
| 第 1 轮 | JVM | 10275（10040-10780） | 527620（506988-560156） | 580512（558520-615684） | 106426340 |
| 第 1 轮 | native | 450（10-1261） | 186084（186012-186224） | 205072（203656-205688） | 230820096 |
| 第 2 轮 | JVM | 10237（10008-10484） | 524652（493860-547320） | 581252（550924-601912） | 106426340 |
| 第 2 轮 | native | 452（449-686） | 186124（186076-186248） | 204760（201388-205096） | 230820096 |

两轮数据稳定：native 冷启动约为 JVM 的 4%，空闲 RSS 约为 35%，1000 次请求后 RSS 仍约为 35%；
失败请求均为 0。native binary 为 221 MB，实验镜像为 439107740 bytes。第 1 轮 native 的最小
10 ms 属于预热后的离群值，中位数与第 2 轮一致。

轻量延迟 sanity check：对 `/api/user/list` 预热 20 次后采样 100 次，JVM `startup 9533 ms`、
p50 21.7 ms、p95 34.9 ms、mean 23.5 ms；native `startup 718 ms`、p50 16.5 ms、p95 22.0 ms、
mean 17.4 ms。native 在该轻量链路上不劣于 JVM。

## 7. 限制

- 标准 `mvn -Pnative native:compile` 不可用；workaround 只在临时目录修补依赖 jar，不修改 Maven 仓库。
- 53 个 logback / fastjson2 类型必须在构建期初始化，且 Netty HTTP/2 upgrade handler 必须运行期初始化；
  这些参数是 GraalVM 25 下 Netty 元数据与 logback 初始化策略冲突的最小收敛结果。
- `/actuator/prometheus` 依赖额外的 OS MXBean 反射注册；否则抓取请求会挂起。
- Nacos config client、Spring Cloud LoadBalancer 的 named child context 与 Kafka 配置反射属于
  native 兼容性缺口，需要上游或单独变更解决。
- Docker 构建环境无法访问 Debian apt 源，镜像使用 TCP 健康检查；挂载的证书私钥必须对容器用户可读。
- 测量只覆盖单机、空闲环境，不代表生产吞吐或峰值延迟。

## 8. 复现步骤

1. `scripts/native-gateway.sh build`；
2. `scripts/native-gateway.sh run local`，用门户证书访问 `/actuator/health`、`/api/user/list`、
   `/actuator/prometheus`；
3. `scripts/native-gateway.sh measure` 两轮；
4. `docker build -f docker/Dockerfile.gateway-native -t iboot-gateway-native .` 并挂载证书运行；
5. B 类门禁按第 5 节的失败阶段复现，预期仍失败。

## 9. 后续

若要把 native 转正，至少需要：

- GraalVM / Spring Cloud Alibaba 修复 legacy `resource-config.json` 解析；
- Spring Cloud LoadBalancer 支持 AOT 下的 named child context；
- Nacos client 在 native 下的 TLS 配置客户端可用；
- Kafka 客户端补齐配置类的反射元数据；
- 同时把 Sentinel 的规则类型改为 `gw-flow`，并补齐运行时验证。

在上述条件满足前，保留本 spike 的 profile、脚本与报告，不切换默认网关。
