# Proposal

## Why

本地 Kind/Helm 基线已部署全栈与 4 个多副本入口链服务（网关、系统、认证、门户），chart 也生成了 HPA 与 PDB，但 C6 的验收判据「压测触发 HPA 扩容」还没有实测证据：HPA 是否真正扩容/缩容、资源 requests/limits 是否合理、PDB 在驱逐时是否生效都未经验证。在进入云上 C5/C6（ACK、ECI/ASK、成本观测）之前，先在本地把弹性行为验证闭环，可以提前暴露指标链路与资源配额问题。

## What Changes

- 新增本地弹性验证工具脚本，对入口链（门户→网关→系统）发起可配置并发与时长的负载，输出吞吐、延迟与错误统计；脚本自包含、不引入宿主机新依赖。
- 以压测验证 CPU HPA 行为：负载上升触发 `iboot-gateway`、`iboot-system` 等入口链服务从最小副本扩容，新副本就绪后共同分担流量；负载停止并经过缩容稳定窗口后回到最小副本；扩容与缩容期间入口请求无非 2xx 响应。
- 以驱逐演练验证 PDB：对多副本服务按 PDB 逐个驱逐，确认 PDB 阻止继续驱逐导致低于 `minAvailable`，同时保持至少一个就绪副本、入口持续可用；演练结束后恢复副本与节点调度。
- 基于实测 CPU/内存调优 `k8s/values/` 中各入口链服务的 requests/limits（含与 JVM 堆参数匹配的内存配额），并在文档记录调优前后数据与依据。
- 更新 `docs/zh|en/33-本地 Kind 与 Helm 部署.md`、`ROADMAP.md`、`scripts/README(.en).md` 与双语锁文件，记录弹性验证步骤、实测结果与本地边界。
- 修复压测暴露的内核冷启动并发竞态：`iboot-kernel` 的 `JwkSetProvider` 让首次并发验签等待同一次公钥集刷新完成，避免新扩容 Pod 首批并发请求返回 401；补充并发单测。
- 不修改业务服务 Java 代码、默认 Compose/dev-init 路径与单副本服务的 HPA 开关。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `kubernetes-deployment`: 增加本地 Kind 基线的弹性伸缩与资源配额要求——多副本入口链按 CPU 负载自动扩容与缩容、单副本服务不启用 HPA、HPA 依赖的指标链路可用、资源配额以实测为依据并支持 PDB 驱逐保护验证。

## Impact

- 代码/配置：新增本地弹性压测/验证脚本（`scripts/`）；修复 `iboot-kernel` 的 `JwkSetProvider` 冷启动并发竞态并补充测试；按实测调优 `k8s/values/` 中入口链服务的 `resources`；`k8s/charts/iboot-service` 如需调整 HPA/PDB 模板仅限可选行为字段，不改变既有默认值。
- 文档：`docs/zh|en/33`、`docs/zh|en/README`、`scripts/README(.en).md`、`ROADMAP.md`（C6 本地部分与 Cloud Native 成熟度）、`docs/en/i18n-lock.json`。
- 依赖：本地弹性验证需宿主机 Compose 中间件、Kind 全栈已发布且 `metrics-server` 就绪；不依赖云上 ACK/ACR。
- 回滚：回退本变更的脚本、values 资源配额与文档；Kind 集群清理仍走 `scripts/kind-cluster.sh down`，不影响 Compose 数据卷。
