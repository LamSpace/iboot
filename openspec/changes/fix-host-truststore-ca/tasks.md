# Tasks

## 1. 信任库构建

- [ ] 1.1 修改 `scripts/tls-init.sh` 的 `build_truststore()`：按 `IBOOT_TRUSTSTORE_CACERTS` → `JAVA_HOME/lib/security/cacerts` → `readlink java` 推导路径定位 JDK cacerts；先复制公共根证书再导入本地 CA；缺失时失败并提示覆盖变量；验证：连续执行两次 `scripts/tls-init.sh --sync-only`，`keytool -list` 均包含 `iboot-local-ca-*` 且公共证书条目数稳定
- [ ] 1.2 更新 `docs/zh|en/27` 的信任库章节与 `docs/zh|en/22` 的模型排障说明，补充 `IBOOT_TRUSTSTORE_CACERTS`、JDK 升级后重跑与重启要求；验证：`scripts/check-docs-i18n.sh` 通过
- [ ] 1.3 检查容器与宿主机启动参数仍指向同一份信任库，未引入 trust-all 或关闭主机名校验；验证：`grep -R "trustStore" scripts/docker docker/*.yml` 只出现预期路径，文档与代码一致

## 2. 回归与验证

- [ ] 2.1 新增 `scripts/regress/truststore.sh`：备份并重建信任库，断言本地 CA 与公共根证书同时存在；用临时 Java 程序以该信任库连接 `dashscope.aliyuncs.com:443`（无网络/代理时明确 SKIP）；用自签名测试证书断言校验失败；验证：脚本通过或输出明确 SKIP，不出现伪通过
- [ ] 2.2 在本地 `dev-init.sh` 全栈重建信任库并重启 `iboot-ai`，调用 `/api/ai/chat` 与一次智能体运行；验证：普通对话返回 200，不再出现 `PKIX path building failed`
- [ ] 2.3 运行现有内部 TLS 回归 `scripts/regress/tls.sh`，确认本地 mTLS、公开入口与内部服务端口行为不变；验证：脚本通过
- [ ] 2.4 运行 `openspec validate fix-host-truststore-ca --strict`；验证：无错误与警告

## Workflow follow-up

- 实施与验收完成后归档该变更。
- JDK 升级后需要重跑 `scripts/tls-init.sh --sync-only` 并重启服务，文档已写明；不新增自动化定时任务。
