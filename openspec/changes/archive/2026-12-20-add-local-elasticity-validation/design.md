# Design

## Context

本地 Kind 基线为单节点控制面（`iboot-control-plane`），由 `scripts/kind-cluster.sh up` 安装 Calico、ingress-nginx、metrics-server 与 local-path-provisioner；入口为 `https://localhost:8443` 经门户到网关、系统与运维控制台。当前 HPA/PDB 现状：

- `k8s/charts/iboot-service/templates/hpa.yaml` 使用 `autoscaling/v2`，仅 CPU 利用率指标，目标为相对 CPU requests 的百分比；`pdb.yaml` 使用 `minAvailable`。
- 入口链 `gateway`、`system`、`auth`、`portal` 双副本并启用 HPA（gateway/system/auth 默认 2→4、70%；portal 2→3、70%）；其余 7 个单副本服务 `hpa.enabled: false`、`pdb.enabled: false`。
- 当前入口链资源配额：gateway requests 250m/512Mi、limits 500m/1Gi；system requests 500m/1Gi、limits 1/2Gi；auth requests 250m/512Mi、limits 500m/1Gi；portal requests 100m/128Mi、limits 500m/512Mi。HPA 扩容阈值分别是 gateway 175m、system 350m、auth 175m、portal 70m。
- 宿主机只有 `curl` 与 `python3`，没有 `wrk`/`hey`/`k6` 等压测工具；`scripts/regress/lib.sh` 已实现经门户授权码 + PKCE 登录换取令牌的流程（`https://localhost` 入口与 `https://localhost/callback` 回调配合 `iboot-portal` 客户端）。
- 门户入口是唯一公开入口，业务请求都会经过门户 nginx、网关与系统服务；压测业务接口可以同时驱动这三个组件的 CPU。

## Goals / Non-Goals

**Goals:**

- 在本机可重复地验证入口链 CPU HPA 扩容、缩容，验证的过程中入口无非 2xx 响应。
- 在本机验证 PDB 在主动驱逐时阻止副本被驱逐到 `minAvailable` 以下。
- 用实测数据校准入口链资源 requests/limits，并把数据与命令写入本地部署文档。

**Non-Goals:**

- 不引入基于自定义 QPS 指标的 HPA（需要集群内 Prometheus 与 Prometheus Adapter，另立项）。
- 不验证云上 ECI/ASK、账单/成本观测（C6 云上部分与 R5 联动）。
- 不修改业务服务 Java 代码、镜像构建方式、默认 Compose/dev-init 路径与单副本服务的扩缩策略；仅修复压测暴露的 `iboot-kernel` `JwkSetProvider` 冷启动并发竞态。
- 不更改 HPA 的默认缩容稳定窗口等行为参数（与集群默认保持一致）。

## Decisions

### D1：新增自包含压测脚本 `scripts/kind-load-test.sh`

- 宿主机只有 `curl` 与 `python3`，不引入额外压测工具；脚本以 bash 作为入口、Python 3 标准库（`urllib`/`ssl`/`threading`/`concurrent.futures`）并发发请求，不依赖第三方库。
- 默认经 `https://localhost:8443` 访问业务接口 `/iboot/api/user/list`（需要令牌且会触发网关鉴权、系统查库/数据权限，能同时拉升网关与系统 CPU；也可用 `--path` 切换为其他 GET 接口）。
- 默认复用 `scripts/regress/lib.sh` 的授权码 + PKCE 登录流程换取令牌（环境变量覆盖入口、账号、密码、CA 证书路径与回调地址）；令牌接近过期或返回 401 时重新登录一次，避免长压测被令牌过期截断。
- 参数：`--duration`（秒）、`--concurrency`（并发数）、`--path`、`--token`（跳过登录）、`--cacert`；输出总请求数、2xx/非 2xx 数、吞吐、p50/p95/p99 延迟与每秒错误数；存在非 2xx 或传输错误时以非零退出，便于验收时直接作为门禁。
- 不把压测脚本并入 `regress.sh`：它是 Kind 弹性验证的独立验收脚本，与既有“独立验收脚本”分类一致。

### D2：CPU HPA 行为验证

- 保持现有 CPU HPA 定义与目标值，不改模板与缩容稳定窗口（Kubernetes 默认 300s），以贴近通用集群行为；若实测发现 70% 目标在合理并发下无法达到，优先提高脚本并发或更换更重业务接口，而不是下调目标。
- 验证前置：`kubectl -n kube-system rollout status deploy/metrics-server` 成功且 `kubectl -n iboot-dev top pods` 有数据；`kubectl get hpa` 的 CURRENT 列是百分比而非 `<unknown>`。
- 验证步骤：
  1. 记录初始 HPA 副本数与 `top pods`；
  2. 以持续时间 ≥ 300s、并发 16 启动 `kind-load-test.sh`（实测 32 并发会让入口链在 1 核 CPU limit 下饱和并产生传输错误/超时，16 并发仍可触发网关与系统扩容且零错误），同时观察 `kubectl get hpa -w` 与 `top pods`；
  3. 断言 `iboot-gateway` 与 `iboot-system` 至少有一个扩容到 `minReplicas` 以上（不超过 `maxReplicas`），新 Pod 就绪后分担流量，压测期间脚本无非 2xx 退出；
  4. 停止压测后等待缩容稳定窗口（≥ 6 分钟）并观察副本数回到 2，剩余 Pod 就绪，入口仍可访问；
  5. 检查单副本服务（`ai`、`file`、`notify`、`job`、`workflow`、`monitor`、`ops`）没有启用的 HPA 且副本数保持 1。
- 本地单节点共享 CPU，若宿主负载导致利用率抖动，以多次采样与稳定状态为准并在文档记录实际压测参数（并发、时长、吞吐）。

### D6：修复内核 JWK 缓存冷启动竞态

- 压测暴露的缺陷：新扩容的 `iboot-system` Pod 首批并发请求返回 401。原因是 `JwkSetProvider.refresh()` 在拉取公钥集前就更新 `lastRefreshAt`，而 `refreshIfStale()` 未加锁；首个线程回源期间，其他并发请求看到节流时间已更新而跳过刷新，缓存仍为空导致验签失败。
- 修复：将 `refreshIfStale()` 改为 `synchronized`，与 `refresh()` 共用同一把锁，使冷启动并发请求等待首个回源完成后读取新缓存；回源失败仍保留既有缓存/返回无公钥的语义。补充并发单元测试（延迟响应的 MockRestServiceServer 验证第二个并发 `resolve` 等待并取得公钥）。该修复位于共享内核鉴权基础设施，不涉及业务服务逻辑。
- 验证：单元测试通过后，使用 `IBOOT_REBUILD_BUILDER=true` 重建共享 builder 与镜像，滚动发布并复跑压测确认扩容期间无非 2xx。

### D3：PDB 驱逐演练

- 利用标准 Eviction API 的 `kubectl drain` 并限定 Pod 选择器，避免影响其他工作负载：
  `kubectl drain iboot-control-plane --pod-selector=app.kubernetes.io/name=iboot-gateway --ignore-daemonsets --delete-emptydir-data --timeout=60s`。
- 单节点条件下 drain 会先将节点标记为不可调度：第一个网关 Pod 被驱逐后因节点被 cordon，替代 Pod 无法调度，剩余 1 个副本；继续驱逐第二个副本会被 PDB（`minAvailable: 1`）拒绝，drain 超时返回非零。演练期间持续探测入口，确认返回 2xx；`kubectl get pdb iboot-gateway` 显示 `ALLOWED DISRUPTIONS` 从 1 变为 0。
- 演练结束必须 `kubectl uncordon iboot-control-plane` 并用 trap/显式步骤保证执行，等待网关恢复 2 个就绪副本身后确认 `ALLOWED DISRUPTIONS` 回到 1。
- 同样对 `IBOOT_*` 入口链中的其他多副本服务可按需演练；验收以网关为目标，因为入口探测可以直接覆盖其可用性。

### D4：资源配额调优

- 在稳态与压测峰值分别采样入口链各 Pod 的 CPU/内存（`kubectl top pods` 多次采样取中位/峰值），并与现有 requests/limits、JVM `Xms/Xmx` 对照；同时查看节点 `Allocatable` 与已分配 requests，确认扩容到 `maxReplicas` 时可调度。
- 调整规则：
  - CPU requests 贴近稳态占用并保留余量，limits 不低于 requests 且能吸收突发；注意修改 CPU requests 会改变 HPA 70% 的触发阈值，调整后必须重新执行 D2 压测确认仍可扩容；
  - 内存 limits 为 JVM 堆（`-Xmx`）留出约 35%–40% 的 Metaspace/直接内存/线程栈余量，内存 requests 覆盖稳态使用量；
  - limits 始终不小于 requests；单副本服务不扩大配额，避免 24GB VM 内存压力。
- 实测数据、调整前后值与理由写入 `docs/zh|en/33-本地 Kind 与 Helm 部署.md`；若现有配额经实测合理，允许只记录数据不调整值。

### D5：文档与路线图

- `docs/zh|en/33` 增加“弹性验证（C6 本地）”章节：前置条件、压测命令与参数、HPA 观察与预期、PDB 演练步骤与预期、资源配额实测表、本地边界（仅 CPU 指标；自定义 QPS、ECI/ASK、账单观测和 R5 不在本次范围）。
- `ROADMAP.md` 将 C6 更新为本地部分已完成（CPU HPA、PDB 与资源调优已验收）并保留自定义 QPS 指标、云上弹性与账单观测为未完成；同步 §2 Cloud Native 成熟度与最近更新日期。
- `scripts/README.md` 与 `scripts/README.en.md` 的脚本索引增加 `kind-load-test.sh`；运行 `bash scripts/check-docs-i18n.sh` 并更新 `docs/en/i18n-lock.json` 哈希。

## Risks / Trade-offs

- **24GB VM 内存压力**：HPA 扩容（system 最多 4 副本、gateway/auth 4 副本、portal 3 副本）叠加宿主中间件可能吃紧 → 压测前停掉非必要 Compose 服务；按 D4 采样节点剩余容量，必要时只验证扩容到 3 副本并记录；不降低判据，只调整 values 配额与测试并发。
- **HPA 触发不到阈值**：system requests 500m 意味着单 Pod 需约 350m 才扩容 → 提高压测并发/时长或使用更重的业务 GET 接口；以实测 CPU 为准，不通过修改目标值规避。
- **缩容耗时较长**：默认 300s 稳定窗口使一次完整验证约需 10 分钟 → 验收任务预留等待时间，期间不做其他变更；文档明确说明缩容不是立即发生。
- **单节点 drain 副作用**：drain 会 cordon 整个节点，可能短暂阻止其他 Pod 调度 → 仅选择网关 Pod，使用超时并保证 `uncordon`；演练期间不并行执行发布或自愈测试。
- **指标延迟**：metrics-server 有采集周期，HPA 决策有延迟 → 使用轮询等待稳定状态与多次采样，不断言瞬时值。
- **压测令牌过期**：长压测跨越令牌有效期时返回 401 → 脚本在 401/临近过期时重新登录；令牌有效期足够长时登录一次即可。
- **脚本登录流程依赖门户登录页表单**：表单或回调地址变化会破坏压测 → 复用 `regress/lib.sh` 已验证的流程，脚本提供 `--token` 入口绕过登录。

## Migration Plan

1. 新增 `scripts/kind-load-test.sh` 并通过 `bash -n` 与合成/小规模试跑验证。
2. 启动宿主机中间件与 Kind 全栈，确认 metrics-server 就绪后执行 HPA 压测与缩容观察。
3. 执行 PDB 驱逐演练并恢复节点调度。
4. 依据实测数据调整 `k8s/values/` 入口链资源配额并重新同步、复测 HPA。
5. 更新文档、ROADMAP 与双语锁文件；执行 `openspec validate --strict`、文档检查与 `mvn -s /home/lam/repo/settings.xml -DskipTests install`。

回滚：回退脚本、values 资源配额与文档；已发布集群重新 `helmfile -f k8s/helmfile.yaml sync` 即可恢复原配额，不影响中间件与数据卷。
