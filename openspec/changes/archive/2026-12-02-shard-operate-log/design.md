# Design

## Context

M3b-1 已合入可关闭的内核审计数据源：`AuditDataSourceProvider` 用 ShardingSphere-JDBC
把逻辑表 `sys_operate_log` 按主键哈希路由到 4 个分片，Snowflake 生成主键，写入源独立于
Druid/Seata 主数据源。当前 `iboot.audit.enabled` 仍为 false，所有服务继续写单表。

读取路径目前只有 monitor/system 各一个 `SqlSessionFactory`，都绑定主数据源；`OperateLogMapper`
与其它 Mapper 在同一个扫描包内，`DataScopeInterceptor` 按 `ol.dept_id` / `ol.operator_name`
改写 SQL。`SchemaMigratorTest` 固定断言 20 个迁移、82 张表；`scripts/regress/smoke.sh` 与
`middleware-least-privilege.sh` 仍直接操作逻辑表名。

## Goals / Non-Goals

**Goals:**

- 把 `sys_operate_log` 的实际写入切到 4 个哈希分片，旧数据保留在只读 legacy 节点。
- 让 monitor/system 的日志页、dashboard、statistics、导出与清理读取同一逻辑表。
- 8 个写入方使用同一逻辑表与同一分片配置，每实例唯一 worker-id。
- 保持 API、数据范围、认证方式、分页与导出语义不变。
- 提供可执行的维护窗口步骤与回滚路径。

**Non-Goals:**

- 不把旧记录回填到 4 个分片；legacy 清理或回填是后续变更。
- 不修改 `sys_login_log`、`undo_log` 或其它表的分片。
- 不实现零停机切换；旧实例无法在 V21 后继续写逻辑表。
- 不引入 ShardingSphere-Proxy 或原生表分区。

## Decisions

### 1. 旧数据保留为 legacy 节点，不回填

V21 把 `sys_operate_log` 改名为 `sys_operate_log_legacy`，再创建 4 张同构分片表。
ShardingSphere 的 `actualDataNodes` 追加 legacy；分片算法按 id 阈值分流：

```text
id < legacy-max-id  -> sys_operate_log_legacy
id >= legacy-max-id -> MurmurHash3(id) % 4
```

`legacy-max-id` 默认 `1000000000000`（10^12）。迁移窗口用
`SELECT COALESCE(MAX(id), 0) FROM sys_operate_log_legacy` 记录实际值，若大于默认值则通过
环境变量注入。旧自增 id 远低于阈值，Snowflake id 约 10^18，不会交叉。

选择不回填的理由：M3b-1 的 `id % 4` 已因 Snowflake 低位分布问题改成 MurmurHash3；
在 SQL 或脚本里复刻同一个哈希是额外风险。legacy 节点让旧数据保持原样，回滚也只需改名。

### 2. V21 的 DDL 顺序

```sql
RENAME TABLE sys_operate_log TO sys_operate_log_legacy;
CREATE TABLE sys_operate_log_0 LIKE sys_operate_log_legacy;
CREATE TABLE sys_operate_log_1 LIKE sys_operate_log_legacy;
CREATE TABLE sys_operate_log_2 LIKE sys_operate_log_legacy;
CREATE TABLE sys_operate_log_3 LIKE sys_operate_log_legacy;
ALTER TABLE sys_operate_log_0 MODIFY id BIGINT NOT NULL;
ALTER TABLE sys_operate_log_1 MODIFY id BIGINT NOT NULL;
ALTER TABLE sys_operate_log_2 MODIFY id BIGINT NOT NULL;
ALTER TABLE sys_operate_log_3 MODIFY id BIGINT NOT NULL;
```

`LIKE` 复制列、索引与 `auth_type`；`MODIFY` 去掉 `AUTO_INCREMENT`，主键保留。legacy 保留
自增属性，但没有新写入。V21 后逻辑表名在物理上不存在，旧实例继续写会失败，因此必须停机。

### 3. 内核扩展：legacy 节点与阈值

`AuditDataSourceProperties` 增加可选字段：

| 属性 | 默认 | 说明 |
|---|---|---|
| `legacy-table` | 空 | 过渡节点表名；为空时不追加 legacy |
| `legacy-max-id` | `1000000000000` | 小于该值的 id 路由 legacy |

`AuditShardingYamlBuilder` 在 `actualDataNodes` 追加 `ds_0.<legacy-table>`（存在时），并把
`legacy-table` / `legacy-max-id` 传入 `AuditIdShardingAlgorithm` 的 props。算法 `init` 读取
这两个属性；`doSharding` 先判 legacy，再走哈希。范围查询仍返回全部目标。

### 4. 读路径：第二个 SqlSessionFactory

- monitor：`OperateLogMapper` 移到 `com.iboot.monitor.infrastructure.audit.mapper`，
  XML 移到 `mapper/audit/OperateLogMapper.xml`。
- system：同样移到 `com.iboot.system.infrastructure.audit.mapper`，
  XML 移到 `mapper/audit/OperateLogMapper.xml`；更新 `DashboardApplicationService`、
  `StatisticsApplicationService` 与测试导入。
- 主 `@MapperScan` 显式 `sqlSessionFactoryRef = "sqlSessionFactory"`，只加载
  `classpath*:mapper/*.xml`；新增 `AuditMyBatisConfig`：
  - `auditSqlSessionFactory` 使用审计数据源（provider 可用时）或主数据源（flag 关闭时）；
  - `auditSqlSessionTemplate`；
  - `@MapperScan(basePackages = "...audit.mapper", sqlSessionTemplateRef = "auditSqlSessionTemplate")`；
  - 挂同一个 `DataScopeInterceptor`；审计工厂关闭二级缓存，避免分片与动态过滤下的缓存语义问题。
- 失败语义：`iboot.audit.enabled=true` 但 provider 不可用时，审计读工厂使用一个连接即抛错的
  DataSource；日志页返回明确错误，不回退主数据源，避免迁移后读到不存在的逻辑表。flag 关闭时
  回退主数据源，保持迁移前行为。

### 5. 8 个写入方与 worker-id

在每个服务的 `application.yml` 的 `iboot` 下增加：

```yaml
iboot:
  audit:
    enabled: ${IBOOT_AUDIT_ENABLED:false}
    worker-id: ${IBOOT_AUDIT_WORKER_ID:<service-base>}
```

固定基值：ai=1、file=2、job=3、monitor=4、notify=5、system=6、workflow=7、auth=8。
默认 `false` 让代码可以先合入；维护窗口内通过环境变量统一打开。多实例部署必须用
`IBOOT_AUDIT_WORKER_ID` 覆盖为唯一值。

### 6. 授权与回归脚本

- 8 个写入方：4 张分片表的 `INSERT`；不授予 legacy 的 `INSERT`。
- system/monitor：分片表的 `INSERT,UPDATE,DELETE`；legacy 的 `DELETE`（清理），SELECT 由
  全局只读授权覆盖。
- `mysql-table-grants.tsv` 用 4 条显式分片行，避免 `sys_operate_log_*` 把 legacy 也授予写入方。
- `smoke.sh` 的计数改为 4 张分片 + legacy 的合计；`middleware-least-privilege.sh` 用
  `sys_operate_log_0` 验证 file 不能删、monitor 可以删。
- `SchemaMigratorTest` 改为 21 个迁移、86 张表，新增分片表/无自增/legacy 断言。

### 7. 切换与回滚

**切换（维护窗口）**

1. 备份 `iboot` 库，记录 `sys_operate_log` 行数与 `MAX(id)`。
2. 停止全部后端服务（`scripts/dev-init.sh --stop`）。
3. 执行 `iboot-db-init`（应用 V21）。
4. 执行 `mysql-grants-init` 应用分片授权。
5. 以 `IBOOT_AUDIT_ENABLED=true` 启动全部服务；确认 8 个服务都创建了审计数据源。
6. 验证日志页、dashboard、statistics、导出、清理与数据范围。
7. 观察一个发布周期，再安排 legacy 清理或回填。

**回滚**

- 停服务。
- 把 4 张分片中的新记录并回 `sys_operate_log_legacy`（显式 id），或从迁移前备份恢复。
- 删除 4 张分片表；把 legacy 改回 `sys_operate_log`；恢复自增上限。
- 关闭 `IBOOT_AUDIT_ENABLED`，启动服务。
- 迁移后**不能只关开关**：写路径会回到主数据源，但逻辑表已不存在，审计会失败。

## Risks / Trade-offs

- **[legacy 阈值]** 旧 id 超过阈值会落到分片但数据在 legacy，`selectById` 会漏。→ 迁移窗口
  记录实际 `MAX(id)` 并注入；默认 10^12 覆盖现有自增范围。
- **[读广播 5 个节点]** 分页与聚合比纯 4 片略慢。→ 4 片 + 小 legacy 表可接受；测最坏页码。
- **[读路径漏挂数据权限]** 新 `SqlSessionFactory` 未挂拦截器会让受限用户看到全部日志。→
  两个工厂显式使用同一 `DataScopeInterceptor`，补受限用户用例。
- **[provider 不可用]** 迁移后读路径回退主数据源会读到不存在的表。→ 启用时 fail closed，
  返回明确错误；flag 关闭才回退。
- **[授权遗漏]** 某服务漏授某张分片 → 审计静默丢失。→ 8 个服务逐一写入验证；权限矩阵覆盖。
- **[worker-id 冲突]** 多实例复用同一值 → 主键冲突。→ 固定基值 + 环境变量；并发唯一性测试。
- **[Seata 代理]** 审计数据源不是 Spring Bean，理论上不会被 AT 代理。→ system/workflow 加
  上下文测试确认；若被代理再补 `excludes-for-auto-proxying`。
- **[直接 SQL 脚本]** smoke/least-privilege 仍查逻辑表会失败。→ 同步改为物理分片。
- **[备份与 golden]** 备份 `tableStats` 会出现分片键。→ 更新回归说明；历史 golden 是否重录
  单独判断。
- **[legacy 永久遗留]** 不清理会让读路径一直广播 5 个节点。→ 保留一个发布/保留周期后单独
  做清理变更。
- **[SchemaMigratorTest 计数]** 固定 20/82 会失败。→ 改为 21/86 并加分片断言。

## Migration Plan

见上文“切换与回滚”。迁移不复制数据，V21 只做重命名与建表，窗口主要花在停服务、授权与验证。

## Open Questions

- legacy 保留多久：由保留策略与运维决定，不阻塞本变更；清理/回填作为后续变更。
