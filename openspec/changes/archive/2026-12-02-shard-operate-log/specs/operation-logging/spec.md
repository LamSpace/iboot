# Spec Delta

## ADDED Requirements

### Requirement: 审计日志分片的迁移与读写切换

逻辑审计表 SHALL 在 M3b-2 后由 4 个哈希分片承载；迁移前的记录 MAY 保留在只读
`sys_operate_log_legacy` 节点，读取、导出与清理 MUST 覆盖全部分片与 legacy。

- 新旧记录 MUST 通过同一逻辑表名可查；旧 id MUST 路由 legacy，新 Snowflake id MUST
  路由 4 个哈希分片。
- legacy 节点 MUST NOT 接收新的审计写入；旧记录仅在保留策略内可查。
- 切换 MUST 在维护窗口执行，旧逻辑表 MUST 先完成备份；回滚 MUST 先恢复旧表，再关闭
  审计数据源。
- 8 个写入方 MUST 使用同一逻辑表与同一分片配置；每个实例 MUST 配置唯一工作节点标识。
- 读路径 MUST 保持既有数据范围、认证方式、分页与导出语义。

#### Scenario: 旧记录在 legacy 节点可读

- **WHEN** 迁移后查询一条迁移前写入的操作日志
- **THEN** 该记录仍出现在日志列表与详情
- **AND** 数据范围与认证方式与迁移前一致

#### Scenario: 新记录写入哈希分片

- **WHEN** 任一写入服务处理一个带审计注解的请求
- **THEN** 新记录落在 4 张哈希分片之一
- **AND** legacy 节点不新增记录

#### Scenario: 读取覆盖全部分片

- **WHEN** 管理员查询、导出或清理操作日志
- **THEN** 结果覆盖 4 张哈希分片与 legacy
- **AND** 不因记录所在物理表不同而遗漏

#### Scenario: 维护窗口迁移

- **WHEN** 执行 V21 迁移
- **THEN** 旧逻辑表被改名为 legacy，4 张分片表被创建
- **AND** 旧实例在窗口内停止写入逻辑表

#### Scenario: 回滚恢复旧表

- **WHEN** 迁移后需要回滚
- **THEN** 分片中的新记录并回 legacy，或从迁移前备份恢复
- **AND** 旧表恢复为 `sys_operate_log` 后再关闭审计数据源
