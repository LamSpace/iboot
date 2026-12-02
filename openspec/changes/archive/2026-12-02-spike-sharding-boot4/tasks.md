# Tasks

## 1. Spike 工程与依赖验证

- [x] 1.1 新建 `spike/sharding-boot4/`（不加入根 reactor），父 POM 使用 Boot 4.0.3，引入 `shardingsphere-jdbc`、`shardingsphere-sharding-core` 5.5.3、MySQL Connector 9.1.0、Druid 1.2.28、Seata 2.5.0、MyBatis 4.0.1；验证：`mvn -s /home/lam/repo/settings.xml -f spike/sharding-boot4/pom.xml -q -DskipTests compile` 通过
- [x] 1.2 记录 `mvn dependency:tree` 中 Groovy、SnakeYAML、Jackson、HikariCP 的最终版本；验证：版本记录写入 Spike 报告草稿
- [x] 1.3 编写最小 `SpikeApplication` 与 Actuator 配置；验证：应用能启动到 health 端点，ShardingSphere 未初始化前不报错

## 2. MySQL TLS 与测试数据

- [x] 2.1 启动项目 Compose 的 `mysql` 服务（仅 mysql），确认 3306 可用且 `require_secure_transport=ON`；验证：`mysqladmin ping` 使用 TLS 成功
- [x] 2.2 在容器内创建临时库 `iboot_spike` 与专用账号，创建 `spike_business` 与 `spike_operate_log_0..3` 四张分片表；验证：四张表结构与单表一致，专用账号可读写
- [x] 2.3 配置 JDBC TLS 参数与 JVM truststore；验证：Spike 应用用 `sslMode=VERIFY_IDENTITY` 连接成功

## 3. ShardingSphere 双数据源

- [x] 3.1 编写 `sharding.yaml`：4 分片 `INLINE` 表达式（`HASH_MOD` 不适用于显式 `tables`）、`id` 分片列、`SNOWFLAKE` 主键生成、Hikari 数据源；验证：YAML 被 ShardingSphere 解析，应用启动无 `!SHARDING` 异常
- [x] 3.2 声明主 `DruidDataSource` 与独立 `auditDataSource`（ShardingSphere）；验证：两个 DataSource Bean 同时存在，主数据源仍为 `@Primary`
- [x] 3.3 编写 `SpikeApplicationTests` 启动测试，断言 `auditDataSource` 为 ShardingSphere 数据源、主数据源为 Druid；验证：测试通过

## 4. 分片行为验证

- [x] 4.1 用 `JdbcTemplate` 向 `spike_operate_log` 插入 20 条记录（不带 id），验证：Snowflake 生成唯一 id，记录分布到 4 个分片
- [x] 4.2 用 MyBatis Mapper 插入一条记录并使用 `useGeneratedKeys`，验证：能取回生成的 id，且 `selectById` 只命中一个分片
- [x] 4.3 验证分页 `ORDER BY operate_time DESC LIMIT offset,limit`、`COUNT`、`GROUP BY DATE()/HOUR()`、`LIKE`；验证：结果与单表基线一致，无跨分片 join
- [x] 4.4 验证 `deleteBeforeDate` 与分片清理；验证：删除后各分片计数正确
- [x] 4.5 验证主数据源本地事务回滚不受审计数据源影响；验证：主表回滚、审计表写入独立成功

## 5. 失败模式与结论

- [x] 5.1 在 `sharding.yaml` 中临时移除 `shardingsphere-sharding-core` 或制造版本冲突，记录启动/查询失败堆栈；验证：报告能区分“配置问题”与“Boot 4 依赖冲突”
- [x] 5.2 汇总 G1–G8 门禁结果，给出 Go / No-Go 与后续建议（JDBC 独立审计数据源 / Proxy / 暂停）；验证：每个门禁有命令或测试输出作为证据

## 6. 报告与索引

- [x] 6.1 编写 `docs/zh/spike/sharding-boot4-report.md` 与 `docs/en/spike/sharding-boot4-report.md`，记录版本、命令、结果、失败堆栈与结论；验证：中英文结构对应
- [x] 6.2 更新 `docs/zh/spike/README.md`、`docs/en/spike/README.md` 索引；验证：报告已登记，代码去向写明“临时工程，已删除”
- [x] 6.3 更新 `ROADMAP.md` M3 状态（spike 结论与下一步）；验证：M3 行反映 Go/No-Go
- [x] 6.4 运行 `python3 scripts/check_docs_i18n.py`；验证：退出码 0

## 7. 清理与归档

- [x] 7.1 删除 `spike/sharding-boot4/`，删除临时库 `iboot_spike`，停止本次启动的 mysql 容器；验证：`find spike -maxdepth 1` 无残留、`docker ps` 无本次新增容器
- [x] 7.2 运行 `openspec validate spike-sharding-boot4 --strict`；验证：通过
- [x] 7.3 归档变更；验证：`openspec list` 无进行中变更，报告与索引已提交

## Workflow follow-up

- 根据 spike 结论决定 M3b：JDBC 独立审计数据源、ShardingSphere-Proxy 或暂停分片。
- 如果 Go，另起变更实施 `sys_operate_log` 分片，不在本 spike 内修改生产表。
