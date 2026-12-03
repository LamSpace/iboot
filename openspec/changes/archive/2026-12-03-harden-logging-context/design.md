# Design

## Context

- 三份 `logback-spring.xml`（`iboot-kernel`、`iboot-gateway`、`iboot-ops`）内容等价，均用 `springProperty scope="context"` 注册 `APP_NAME`、`LOG_HOME` 与 9 个 `KAFKA_*` 属性。
- Kafka appender 的 `LogstashEncoder` 只配置了 `customFields` 与时间格式；`includeContext` 使用默认值 `true`，因此 logger context 的全部属性被写入 JSON。
- 日志经 Kafka `iboot-logs`、Logstash 进入 `iboot-logs-*`；实测文档包含 `KAFKA_SASL_PASSWORD`、`KAFKA_TRUSTSTORE_PASSWORD` 等字段，凭据可在 Elasticsearch 与 Grafana 日志面板中直接读取。
- `traceId`/`spanId` 来自 MDC，不是 logger context；`app` 来自显式 `customFields`。
- 本地 Kafka 使用 SASL/PLAIN，日志账号为 `iboot_log`，口令来自 `.env` 的 `KAFKA_LOG_PASSWORD`；旧消息保留 24 小时。

## Goals / Non-Goals

**Goals:**

- 从源头阻止 context 与凭据进入结构化日志，同时保留 `app`、`message`、`traceId`/`spanId`。
- 提供可审计、可重复执行的历史敏感字段清理。
- 完成被泄漏的 Kafka 日志凭据轮换，并处理 Kafka 旧缓冲。
- 用静态与运行时回归防止回归。

**Non-Goals:**

- 不删除整条日志或整个索引；不改变日志保留周期。
- 不修改业务日志内容、日志级别或 Trace-Log 关联字段。
- 不自动轮换生产凭据；生产轮换由同一 Runbook 人工执行。
- 不引入新的日志后端或采集组件。

## Decisions

### D1：关闭 context，保留显式字段与 trace MDC

三份配置的 `LogstashEncoder` 统一改为：

```xml
<encoder class="net.logstash.logback.encoder.LogstashEncoder">
    <customFields>{"app":"${APP_NAME}"}</customFields>
    <timestampPattern>yyyy-MM-dd'T'HH:mm:ss.SSSXXX</timestampPattern>
    <includeContext>false</includeContext>
    <includeMdc>true</includeMdc>
    <includeMdcKeyName>traceId</includeMdcKeyName>
    <includeMdcKeyName>spanId</includeMdcKeyName>
</encoder>
```

- `includeContext=false` 移除全部 `springProperty` context 字段。
- `includeMdcKeyName` 把 MDC 限定为 `traceId`/`spanId`，避免未来新增的 MDC 字段再次意外泄漏；如后续需要更多 MDC，按 Runbook 显式加入白名单。
- 控制台与文件 appender 的 pattern 不变，traceId 展示与本地排障不受影响。
- 不使用 `excludeMdcKeyName` 黑名单：黑名单只能拦截已知键，无法防止未来新增敏感 MDC。

### D2：历史清理脚本 `scripts/log-sanitize.sh`

- 目标索引默认 `iboot-logs-*`，字段默认登记为 11 个 context 键：`APP_NAME`、`LOG_HOME`、`KAFKA_LOGGING_ENABLED`、`KAFKA_BOOTSTRAP_SERVERS`、`KAFKA_SECURITY_PROTOCOL`、`KAFKA_TRUSTSTORE_LOCATION`、`KAFKA_TRUSTSTORE_PASSWORD`、`KAFKA_TRUSTSTORE_TYPE`、`KAFKA_SASL_MECHANISM`、`KAFKA_SASL_USERNAME`、`KAFKA_SASL_PASSWORD`。
- 默认 dry-run：对每个字段执行 `_count`（`exists` 查询），汇总匹配文档数，不写入。
- `--apply`：执行 `_update_by_query`，painless 脚本对每条文档 `ctx._source.remove(field)`；`conflicts=proceed`，不删除文档，保留 `message`、`traceId`、`app` 等字段。
- 使用 `ELASTIC_PASSWORD` 管理员账号；缺失时拒绝执行。请求走本地 CA，索引可通过 `--index` 覆盖。
- 执行后再次 `_count` 验证为 0；重复执行幂等。
- 不做整索引重建：清理只需要删字段，重建会放大窗口与风险。

### D3：轮换被泄漏的 Kafka 日志凭据

- 泄漏账号是日志生产者 `iboot_log`；轮换步骤写入新 Runbook：
  1. 生成新口令，更新根目录 `.env` 的 `KAFKA_LOG_PASSWORD`。
  2. 重新创建 Kafka 容器使 broker JAAS 用户表加载新口令（单节点本地环境）。
  3. 重启全部后端服务，使日志生产者使用新口令。
  4. 用旧口令连接应认证失败，新口令连接成功且继续写入 `iboot-logs`。
- Kafka 旧消息默认由 24h 保留期淘汰；Runbook 提供可选的 topic 清理步骤（停止日志消费者/生产者后删除并重建 `iboot-logs`），不作为自动任务。
- 本地文件日志的 pattern 不输出 context，验证后无需清理；如发现历史文件含凭据，按 Runbook 手工删除对应行或轮转文件。

### D4：回归分静态与运行时

新增 `scripts/regress/log-hygiene.sh`：

1. **静态**：解析三份 `logback-spring.xml`，断言 `LogstashEncoder` 含 `includeContext=false`，且 MDC 白名单只包含 `traceId`/`spanId`。
2. **运行时**：登录并发一次请求，从 `X-Trace-Id` 取标识；等待日志落库后查询 ES：
   - `traceId:<id>` 必须命中，证明 Trace-Log 仍可用；
   - `KAFKA_SASL_PASSWORD:*` 必须为 0，证明新日志不再带凭据；
   - 如命中非 0，提示先执行 `scripts/log-sanitize.sh --apply` 清理历史文档。
3. 接入 `scripts/regress/regress.sh`；CI 全栈回归执行。日志链路关闭时明确失败，不静默跳过。

### D5：文档与路线图

- `docs/zh/11` / `docs/en/11` 的日志章节登记 JSON 字段白名单与「不得输出 context」约束。
- 新增中英 Runbook `docs/zh/32-日志敏感字段清理与凭据轮换.md` / `docs/en/32-log-sanitization-and-credential-rotation.md`，覆盖 dry-run、apply、Kafka 轮换、旧缓冲与验证。
- `ROADMAP.md` §8.2 增加日志字段最小化与清理条目，§10 风险登记增加「日志 context 泄漏凭据」，并更新 i18n 哈希。

## Risks / Trade-offs

- **未来新增 MDC 字段被白名单丢弃** → 需要时在 Runbook 指导下显式加入 `includeMdcKeyName`；这是有意的安全默认值。
- **历史清理脚本误删业务字段** → 字段列表固定且可覆盖；`_update_by_query` 只 `remove` 指定键；默认 dry-run，apply 后复核 `_count`。
- **大索引 update_by_query 耗时** → 本地索引量小；脚本输出匹配数，必要时按 `--index` 分批。生产大索引另评估。
- **轮换口令需要重启 Kafka 与全部后端** → 本地单节点可接受；在 Runbook 中按顺序执行并验证旧口令失败，避免半轮换。
- **旧 Kafka 消息仍可能被读取** → 默认等待 24h 保留期；需要立即收敛时按 Runbook 删除并重建 topic。
- **`ELASTIC_PASSWORD` 只应交给清理任务** → 脚本在缺失时拒绝执行，不读取 Grafana 只读账号；不把管理员口令写入仓库。

## Migration Plan

1. 修改三份 logback 配置，重新构建并重启后端；确认新日志 JSON 只含白名单字段。
2. 先 dry-run `scripts/log-sanitize.sh`，确认匹配数量；再 `--apply` 清理历史字段并复核为 0。
3. 轮换 `KAFKA_LOG_PASSWORD`，重建 Kafka 与重启后端；验证旧口令失败、新口令投递正常。
4. 执行 `log-hygiene.sh` 与全量回归；更新文档、i18n 哈希与 ROADMAP。
5. 回滚：恢复 logback 配置并重启服务；清理脚本不改文档结构，无法自动恢复已删除字段（字段本身为敏感信息，不提供恢复）。
