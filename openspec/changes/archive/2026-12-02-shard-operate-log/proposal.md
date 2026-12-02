# Proposal

## Why

M3b-1 已交付默认关闭的内核审计数据源，但 `sys_operate_log` 仍是单表：8 个服务写入、
monitor/system 读取，日志随运行时间增长。M3b-2 把该表切到 4 个哈希分片，并把旧数据保留为
只读 legacy 节点，让分片真正生效；这是 M3 的收口步骤，也是验证 8 个服务共同写入分片表的
唯一机会。

## What Changes

- **BREAKING（部署窗口）**：V21 将 `sys_operate_log` 改名为 `sys_operate_log_legacy`，
  新建 `sys_operate_log_0..3`（无 `AUTO_INCREMENT`）。旧实例不能再写逻辑表，切换必须在
  停机窗口执行。
- 内核审计数据源支持 legacy 节点：`actualDataNodes` 追加 legacy；旧 id 路由 legacy，
  新 Snowflake id 按 MurmurHash3 路由到 4 个分片。
- monitor/system 增加审计 `SqlSessionFactory` 与 `SqlSessionTemplate`，把 `OperateLogMapper`
  移出主扫描包并挂同一 `DataScopeInterceptor`；未启用时回退主数据源，启用后读取逻辑表分片。
- 8 个写入服务启用 `iboot.audit.enabled` 并分配唯一 `worker-id`；URL/账号/口令继续继承
  主数据源。
- 授权矩阵改为 4 张分片表；system/monitor 对分片与 legacy 有 UPDATE/DELETE，其它写入方
  只有分片 INSERT。
- 更新回归脚本（smoke、least-privilege）、`SchemaMigratorTest`（21 个迁移/86 张表）、
  中英文文档与规格增量。
- 旧记录不复制：legacy 保留一个发布周期或保留策略周期，后续清理变更再删除。

## Capabilities

### New Capabilities

无。

### Modified Capabilities

- `operation-logging`: 新增“审计日志分片的迁移与读写切换”要求，覆盖 legacy、读路径、
  8 个写入方与回滚语义。
- `ops-monitoring`: 审计表归属与统一写入要求改为“同一逻辑表 + 所有者定义的物理分片”，
  查询/导出覆盖全部分片与 legacy。
- `middleware-auth`: 审计表授权从逻辑表改为物理分片表；legacy 只授予 system/monitor 的
  清理权限。

## Impact

- 数据库：V21 重命名旧表并创建 4 张分片表；`sys_login_log`、`undo_log` 不变。
- 代码：`iboot-kernel`（legacy 路由）、`iboot-monitor`/`iboot-system`（审计读工厂与 Mapper
  包）、8 个服务的 `application.yml`、`scripts/mysql-table-grants.tsv`、回归脚本、
  `SchemaMigratorTest`。
- 运行：8 个服务多一个审计 Hikari 池；每实例唯一 `worker-id`；monitor/system 读路径走
  审计数据源。
- 部署：需要维护窗口与备份；回滚必须恢复旧表，不能只关闭开关。
- 兼容：API 不变；日志页、dashboard、statistics、导出与清理的对外行为不变。
