# Tasks

## 1. 压测脚本

- [x] 1.1 新增 `scripts/kind-load-test.sh`：bash 入口 + Python 3 标准库并发 HTTPS GET（必须用本地 CA 校验，禁止跳过证书），默认复用 `scripts/regress/lib.sh` 的授权码 + PKCE 登录换取令牌（多副本登录失败自动重试）并支持 `--token` 绕过登录；支持 `--duration`、`--concurrency`、`--path`、`--cacert`；输出请求总数、2xx/非 2xx 数、状态码与传输错误分类、吞吐与 p50/p95/p99 延迟，出现非 2xx 或传输错误时非零退出；运行 `bash -n scripts/kind-load-test.sh` 与 `--help` 确认语法与用法输出，缺参数/非法参数给出清晰错误并非零退出
- [x] 1.2 更新 `scripts/README.md` 与 `scripts/README.en.md` 的脚本索引，加入 `kind-load-test.sh` 的用途、参数与独立验收定位；运行 `bash scripts/check-docs-i18n.sh` 通过

## 2. 本地基线准备与采样

- [x] 2.1 启动本地最小中间件前置并执行 `scripts/kind-cluster.sh up`、`secrets`、`scripts/kind-images.sh` 与 `helmfile -f k8s/helmfile.yaml sync`，确认全部 Deployment 就绪、`kubectl -n kube-system rollout status deploy/metrics-server` 成功、`kubectl -n iboot-dev top pods` 有数据且各 HPA 的 CURRENT 为百分比而非 `<unknown>`
- [x] 2.2 记录基线数据：`kubectl -n iboot-dev get hpa`（min/max/current/target）、入口链（gateway/system/auth/portal）稳态 `top pods` CPU/内存多次采样、节点 `Allocatable` 与已分配 requests；确认单副本服务（ai/file/notify/job/workflow/monitor/ops）无启用 HPA 且副本为 1
- [x] 2.3 压测脚本实机试跑：以短时长小并发（如 `--duration 10 --concurrency 4`）经 `https://localhost:8443` 执行一次，确认授权码 + PKCE 登录、本地 CA 校验与统计输出正常，脚本退出码符合预期，入口 `/` 仍返回 200
- [x] 2.4 修复压测暴露的内核冷启动并发竞态：`iboot-kernel` 的 `JwkSetProvider.refreshIfStale()` 与刷新共用同步锁，使首次并发验签等待同一次公钥集刷新完成而不是返回空公钥；更新方法 Javadoc，并在 `JwkSetProviderTest` 增加并发首次解析用例；运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel -am test -Dtest=JwkSetProviderTest -Dsurefire.failIfNoSpecifiedTests=false` 通过
- [x] 2.5 重建共享 builder 与镜像并同步：执行 `IBOOT_REBUILD_BUILDER=true IBOOT_KIND_IMAGE_TAG=<current-tag>-c6 bash scripts/kind-images.sh` 与 `helmfile -f k8s/helmfile.yaml sync`，确认全部 Pod 就绪且镜像 tag 已更新

## 3. HPA 扩容与缩容验收

- [x] 3.1 压测触发扩容：持续运行 `scripts/kind-load-test.sh --duration 300 --concurrency 16 --path /iboot/api/user/list`（32 并发会使入口链在 1 核 CPU limit 下饱和并出现传输错误，实测 16 并发即可触发扩容且零错误），同时轮询 `kubectl -n iboot-dev get hpa` 与 `top pods`；确认 `iboot-gateway` 或 `iboot-system` 至少一个副本数升到 2 以上且不超过 maxReplicas，新 Pod 就绪并分担流量，脚本无非 2xx 且退出码为 0；记录扩容时间、峰值利用率与吞吐/延迟
- [x] 3.2 负载停止后缩容：压测结束后等待缩容稳定窗口（≥ 6 分钟），确认 `iboot-gateway`、`iboot-system` 等副本数回到 `minReplicas`（2），全部 Pod 就绪，入口 `/` 与业务接口正常；记录缩容耗时
- [x] 3.3 单副本不参与自动伸缩：运行 `kubectl -n iboot-dev get hpa` 与 `get deploy`，确认仅入口链四个服务存在 HPA，单副本服务无 HPA、副本数保持 1

## 4. PDB 驱逐演练

- [x] 4.1 在持续探测入口（本地 CA 访问 `https://localhost:8443/`）的同时执行 `kubectl drain iboot-control-plane --pod-selector=app.kubernetes.io/name=iboot-gateway --ignore-daemonsets --delete-emptydir-data --timeout=60s`；确认只驱逐了一个网关 Pod 后因 PDB 阻止继续驱逐而超时返回非零，期间网关保持至少 1 个就绪副本、`kubectl -n iboot-dev get pdb iboot-gateway` 的 ALLOWED DISRUPTIONS 变为 0、入口探测无非 2xx；演练结束执行 `kubectl uncordon iboot-control-plane` 并等待网关恢复 2 个就绪副本、ALLOWED DISRUPTIONS 回到 1，记录相关事件与结果
- [x] 4.2 确认驱逐演练未影响其余工作负载与中间件访问：全部 Pod 就绪、认证与其他业务服务无重启异常、入口业务接口返回正常；若发现任何非 2xx 或未恢复副本，排查并复测后才可勾选

## 5. 资源配额调优

- [x] 5.1 依据 2.2、3.1、3.2 的实测 CPU/内存数据与 JVM 堆参数核对入口链配额，必要时调整 `k8s/values/{gateway,system,auth,portal}.yaml` 的 requests/limits（保证 limits ≥ requests、内存 limits 覆盖堆外余量、CPU requests 变化后 HPA 阈值仍可达），并在文档记录调优前后数据与依据；运行 `helmfile -f k8s/helmfile.yaml template` 验证渲染出的配额与预期一致
- [x] 5.2 应用配额调整（`helmfile -f k8s/helmfile.yaml sync`）后复跑一次压测（如 `--duration 180 --concurrency 16`），确认入口链仍能触发 HPA 扩容且无非 2xx，等待缩容回最小副本；若未调整配额，则确认同步后 HPA 与入口行为无回归并记录复测结果

## 6. 文档与验证

- [x] 6.1 更新 `docs/zh/33-本地 Kind 与 Helm 部署.md` 与 `docs/en/33-local-kind-helm-deployment.md`，新增本地弹性验证章节：前置条件、压测命令与参数、HPA 扩容/缩容观察与预期、PDB 驱逐演练步骤与预期、资源配额实测表与调优依据、本地边界（仅 CPU 指标；自定义 QPS 指标、云上 ECI/ASK 与账单观测不在本次范围）
- [x] 6.2 更新 `ROADMAP.md`：C6 记录本地 CPU HPA、PDB 与资源调优验收结果，保留自定义 QPS 指标与云上弹性/成本观测未完成；同步 §2 Cloud Native 成熟度与最近更新日期
- [x] 6.3 运行 `bash scripts/check-docs-i18n.sh`（必要时 `--update-hashes` 更新 `docs/en/i18n-lock.json`）通过；运行 `openspec validate add-local-elasticity-validation --strict` 通过；运行 `mvn -s /home/lam/repo/settings.xml -DskipTests install` 确认无代码构建回归

## Workflow follow-up

- 按项目评审要求完成后归档本变更。
- 归档后核对 `openspec/specs/kubernetes-deployment/spec.md` 的新增需求已同步，且 `ROADMAP.md` 与文档链接有效。
