# Proposal

## Why

C8 要在本地验证 `iboot-gateway` 的 GraalVM Native 可行性，但仓库目前没有任何 AOT / native 配置；网关又依赖 Spring Cloud Gateway、Nacos 发现、Sentinel 与自定义日志、授权过滤器，哪些能力能进入 native image 没有结论。

直接切换默认部署会同时引入构建复杂度、JIT 性能损失与运行期治理能力缺失的风险。因此先用一个可复现的 spike 回答：native 网关能否启动、核心链路是否可用、内存与冷启动相对 JVM 有多少收益，以及 Sentinel / Nacos 等门禁能力是否兼容。

## What Changes

- 在 `iboot-gateway` 增加 `native` Maven profile / `native-maven-plugin` 声明，使用 GraalVM 25 工具链产出 native binary；只在显式 `-Pnative` 时生效，不影响默认构建。
- 新增 `scripts/native-gateway.sh`，提供 `build` / `run` / `measure`，封装 AOT 构建、启动、健康探测与 JVM/native 对比采样。
- 新增 `docker/Dockerfile.gateway-native`：把 native binary 复制到 Docker Hub 基础镜像，非 root 运行；仅作为实验镜像，不进入默认 Compose/Helm。
- 执行 A 类判据：native 构建成功、binary/镜像启动、静态路由经 HTTPS + 客户端证书可用、`X-Trace-Id` 与 `/actuator/prometheus` 可用、SIGTERM 优雅退出。
- 记录 B 类门禁：Sentinel 运行期限流、Nacos discovery、Kafka log appender；失败只作为限制记录，不阻塞 C8 完成，但 native 不转正。
- 产出中英文 spike 报告，登记索引并更新 ROADMAP C8 状态。
- 明确不修改默认部署路径、不切换 Compose/Helm、不做全服务 native、不接入 CI 流水线、不修改 `api-gateway` / `container-deployment` 规格。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

（无。这是可行性验证与报告，不改变规格行为；`.openspec.yaml` 已设置 `skip_specs: true`。）

## Impact

- 代码：`iboot-gateway/pom.xml`（native profile）、`scripts/native-gateway.sh`、`docker/Dockerfile.gateway-native`；不修改业务代码与默认构建。
- 文档：`docs/zh|en/spike/graalvm-gateway-spike-report.md`、`docs/zh|en/spike/README.md`、`docs/zh|en/23-微服务底座操作指南.md`、`docs/zh|en/08-部署指南.md`、`docker/README.md` / `README.en.md`、`scripts/README.md` / `README.en.md`（按最终保留的资产更新）、`ROADMAP.md`。
- 依赖：GraalVM 25 工具链（本机已装 25.0.3）；`native-maven-plugin` 版本由 Boot 4.0.3 管理；不新增运行期依赖。
- 数据 / API / 前端：无变化。
- 回滚：删除 native profile、脚本、Dockerfile 与报告即可；默认部署不受影响。
