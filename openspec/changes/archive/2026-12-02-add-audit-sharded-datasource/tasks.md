# Tasks

## 1. 依赖与版本

- [x] 1.1 在根 `pom.xml` 增加 ShardingSphere 版本属性与依赖管理条目；运行
  `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel dependency:tree -Dincludes=org.apache.shardingsphere`
  确认解析到 5.5.3。
- [x] 1.2 在 `iboot-kernel/pom.xml` 显式声明 6 个模块（jdbc、sharding-core、
  infra-data-source-pool-hikari、standalone-mode-repository-memory、authority-simple、
  parser-sql-engine-mysql）；运行
  `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel -am -DskipTests package`
  确认构建成功，且 dependency tree 包含全部 6 个模块。

## 2. 审计数据源

- [x] 2.1 新增 `AuditDataSourceProperties`（enabled、url、username、password、database-name、
  table、shard-count、worker-id）；单元测试验证默认值、`shard-count >= 2` 与 worker-id 范围校验。
- [x] 2.2 新增 YAML 构造器，生成 `databaseName`、Hikari `ds_0`、`actualDataNodes`、
  `CLASS_BASED` 审计哈希算法与带 `worker-id` 的 `SNOWFLAKE`；单元测试验证生成内容，并验证
  缺 worker-id 或非法分片数时给出明确异常。
- [x] 2.3 新增 `AuditDataSourceProvider`：持有 ShardingSphere 数据源与 JdbcTemplate，提供
  `getDataSource()` / `getJdbcTemplate()`，实现关闭钩子；上下文测试确认没有额外的
  `DataSource` 或 `JdbcOperations` Bean 注册。
- [x] 2.4 配置默认值按 `spring.datasource.druid.*` → `spring.datasource.*` 回退；上下文测试
  分别用 Druid 形态与 Hikari 形态（`iboot-ai`）验证 url、username、password 解析正确。

## 3. 内核日志自动配置

- [x] 3.1 `KernelLoggingAutoConfiguration` 在 `iboot.audit.enabled=true` 时使用 provider 的
  JdbcTemplate，关闭时回退主数据源；单元测试分别断言两条路径。
- [x] 3.2 启用时用 provider 的目标表做启动校验；校验失败只记录错误且不阻止上下文启动；
  单元测试覆盖成功与失败两个分支。
- [x] 3.3 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel test -Dtest='OperateLogRecorderTest,KernelLoggingAutoConfigurationTest'`
  确认既有测试与新增测试全部通过。

## 4. 真实写入路径集成测试

- [x] 4.1 新增 Testcontainers MySQL 测试：创建 4 张临时分片表，按生产参数构造 provider，
  用真实 `OperateLogRecorder` 连续写入 20 条不带 id 的记录；断言 4 张物理表非空且行数合计 20。
- [x] 4.2 在同一集成测试中断言：`selectById` 只命中一个分片；分页、`COUNT`、
  `GROUP BY DATE()/HOUR()`、`LIKE` 返回预期结果；按时间删除生效。
- [x] 4.3 在同一集成测试中用两个不同 `worker-id` 的 provider 并发写入，断言生成的 id 全局唯一；
  运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel test -Dtest=AuditShardingIT`
  确认通过。
- [x] 4.4 在 `.github/workflows/regress.yml` 的定向测试步骤中加入 `AuditShardingIT`（Docker
  不可用时按 Testcontainers 的 `disabledWithoutDocker` 跳过）；确认 YAML 语法与步骤名称正确。

## 5. 文档

- [x] 5.1 在 `docs/zh/23-微服务底座操作指南.md` §11.10 与
  `docs/en/23-microservice-foundation-guide.md` 对应位置记录 `iboot.audit.*` 配置、
  默认关闭语义与 M3b-2 的启用步骤；运行 `python3 scripts/check_docs_i18n.py` 确认双语通过。
- [x] 5.2 更新 `ROADMAP.md` 的 M3 行：标注 M3b-1 基础设施完成、M3b-2 待执行；人工检查链接
  与状态描述与当前实现一致。

## 6. 集成校验

- [x] 6.1 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel -am test`，并运行
  `mvn -s /home/lam/repo/settings.xml -pl iboot-monitor,iboot-system test -Dtest='LogControllerTest'`，
  确认开关关闭时既有行为不变。
- [x] 6.2 运行 `mvn -s /home/lam/repo/settings.xml -DskipTests package`，记录 `iboot-kernel`
  jar 体积变化；确认没有把 ShardingSphere 自动配置类误带入主数据源路径。
- [x] 6.3 用 `iboot.audit.enabled=false` 与 `true` 各启动一个内核测试上下文，确认关闭时上下文
  与变更前一致、启用时可以创建 provider；把结果记录到变更的实现说明中。

## 实现记录

- **单元测试**：内核 60 个测试通过；新增审计相关测试 30 个通过。
- **集成测试**：`AuditShardingIT` 3 个用例通过——20 条无 id 记录分布到 4 个分片；
  详情、分页、`COUNT`、`GROUP BY DATE()/HOUR()`、`LIKE`、按时间删除均正确；两个 worker-id
  并发写入 100 条主键无重复。
- **实现中修正的设计问题**：`id % 4` 不可用。Snowflake 的低 12 位是毫秒内序列，时间戳与
  worker-id 位都按 4 对齐；跨毫秒插入时序列归零，连续记录集中到同一分片。已改为
  `CLASS_BASED` 的 `AuditIdShardingAlgorithm`（MurmurHash3 混合后取模），并补充
  “跨毫秒序列归零仍覆盖 4 个分片”的单元测试。
- **依赖矩阵**：ShardingSphere 5.5.3 需要 `commons-lang3` 3.18+ 的 `Strings`；项目原
  3.14.0 已对齐到 Boot 4 管理的 3.19.0。HikariCP 需显式声明（ShardingSphere 的 Hikari
  池模块不传递本体）。
- **体积**：`iboot-kernel` jar 68,533 → 190,324 字节，增量几乎全部来自内嵌 CycloneDX SBOM
  对 ShardingSphere 依赖图的记录；新增类约 18 KB（未压缩）。运行时新增 73 个 ShardingSphere
  jar 约 5.37 MB，HikariCP 172 KB。
- **自动配置边界**：`META-INF/spring/...AutoConfiguration.imports` 仍只有 4 个内核配置，
  没有 ShardingSphere 的 Spring Boot 自动配置类。
- **文档**：`python3 scripts/check_docs_i18n.py` 通过；中英文文档与锁文件已更新。
- **回归**：`iboot-monitor` 的 `LogControllerTest` 3 个用例通过；全仓 `package` 成功。

## 后续（不在本变更内）

- M3b-2：V21 迁移、创建 `sys_operate_log_0..3`、切换 monitor/system 读路径、更新授权、
  在 8 个服务打开开关并完成停机切换与回滚演练。
