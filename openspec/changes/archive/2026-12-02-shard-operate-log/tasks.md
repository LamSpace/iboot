# Tasks

## 1. 内核 legacy 节点

- [x] 1.1 `AuditDataSourceProperties` 增加可选 `legacy-table` 与 `legacy-max-id`；单元测试验证默认值、空 legacy 与非法阈值。
- [x] 1.2 `AuditShardingYamlBuilder` 在配置 legacy 时把 `ds_0.<legacy-table>` 追加到 `actualDataNodes`，并把两个属性写入算法 props；单元测试断言 YAML 内容与未配置 legacy 时的纯 4 片形态。
- [x] 1.3 `AuditIdShardingAlgorithm` 增加 legacy 分支与 `init` 读取；单元测试覆盖旧 id、阈值边界、新 id 与兼容无 legacy 的配置。
- [x] 1.4 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel test -Dtest='AuditDataSourcePropertiesTest,AuditShardingYamlBuilderTest,AuditIdShardingAlgorithmTest,AuditShardingIT'` 确认通过。

## 2. V21 迁移

- [x] 2.1 新增 `V21__shard_operate_log.sql`：重命名旧表、创建 4 张分片表、去除 `id` 自增；在 Testcontainers MySQL 上执行迁移并确认 4 张表、legacy 与索引存在。
- [x] 2.2 更新 `SchemaMigratorTest`：迁移数 20→21、表数 82→86；新增 4 张分片、`id` 无 `AUTO_INCREMENT`、legacy 存在与 `auth_type` 列断言。
- [x] 2.3 新增迁移集成测试：预置含旧 id 的 `sys_operate_log` 行，执行 V21 后确认旧行仍在 legacy、分片为空、旧行可通过逻辑表查询；运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-db-init test -Dtest=SchemaMigratorTest` 通过。

## 3. 读路径

- [x] 3.1 monitor：把 `OperateLogMapper` 移到 `infrastructure.audit.mapper`，XML 移到 `mapper/audit/`；主 `@MapperScan` 显式 `sqlSessionFactoryRef`，新增 `AuditMyBatisConfig` 与 `auditSqlSessionFactory`/`auditSqlSessionTemplate`；启动上下文测试通过。
- [x] 3.2 system：同样迁移 `OperateLogMapper`，更新 `DashboardApplicationService`、`StatisticsApplicationService` 与测试导入；仪表盘/统计单测通过。
- [x] 3.3 两个审计工厂都挂 `DataScopeInterceptor`，并实现“启用但 provider 不可用时 fail closed、未启用时回退主数据源”；补受限用户与 provider 不可用测试。
- [x] 3.4 新增 monitor 的审计读集成测试：Testcontainers MySQL + 4 张分片表 + 真实 Mapper，覆盖列表、详情、分页、`COUNT`、`GROUP BY DATE()/HOUR()`、`LIKE`、导出与按时间删除；运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-monitor test -Dtest=AuditReadIT` 通过。
- [x] 3.5 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-monitor,iboot-system test`，确认日志页、dashboard、statistics 既有测试通过。

## 4. 开启、授权与回归脚本

- [x] 4.1 8 个服务的 `application.yml` 增加 `iboot.audit.enabled`（默认 false）与唯一 `worker-id`（ai=1…auth=8）；用配置测试或启动日志确认每个服务解析到预期值。
- [x] 4.2 更新 `scripts/mysql-table-grants.tsv`：8 个写入方对 4 张分片 `INSERT`，system/monitor 对分片 `INSERT,UPDATE,DELETE`、对 legacy `DELETE`；运行 `scripts/mysql-grants-init.sh` 的干跑或本地 MySQL 验证授权生效。
- [x] 4.3 更新 `scripts/regress/smoke.sh` 为 4 张分片 + legacy 的计数合计；更新 `scripts/regress/middleware-least-privilege.sh` 使用 `sys_operate_log_0`；本地执行两个脚本的关键断言通过。
- [x] 4.4 在 system/workflow 的 Seata 开启上下文测试中确认审计数据源未被 AT 代理；如被代理，补 `excludes-for-auto-proxying` 并记录。

## 5. 文档与规格

- [x] 5.1 更新 `docs/zh/07-数据库设计.md` 与 `docs/en/07-database-design.md`：逻辑表、4 张分片、legacy、索引与迁移说明；同时校正原有与 baseline 不一致的 DDL 描述。
- [x] 5.2 更新 `docs/zh/23-微服务底座操作指南.md` §11.10/§11.12 与英文对应位置：分片读写路径、授权、legacy 与回滚；运行 `python3 scripts/check_docs_i18n.py` 通过。
- [x] 5.3 更新 `ROADMAP.md` M3 行为 M3b-2 完成状态；确认链接与描述与实现一致。
- [x] 5.4 在备份/回归说明中记录 `tableStats` 新增分片键的影响；检查 `scripts/regress/golden/job-equivalence.json` 是否需要重录并记录结论。

## 6. 集成验证与切换演练

- [x] 6.1 运行 `mvn -s /home/lam/repo/settings.xml -pl iboot-kernel,iboot-db-init,iboot-monitor,iboot-system -am test`，确认新增与既有测试全部通过。
- [x] 6.2 运行 `mvn -s /home/lam/repo/settings.xml -DskipTests package`，确认全仓构建成功。
- [x] 6.3 在本地/compose 环境演练维护窗口：备份 → 停服务 → V21 → 授权 → 以 `IBOOT_AUDIT_ENABLED=true` 启动 → 验证日志页/dashboard/统计/导出/清理 → 记录结果。
- [x] 6.4 演练回滚：把分片新记录并回 legacy、删除分片、恢复旧表名、关闭开关、启动服务；确认日志页可读旧记录。
- [x] 6.5 运行 `openspec validate shard-operate-log` 与 `python3 scripts/check_docs_i18n.py`，确认规格与双语文档通过；`--strict` 下 middleware-auth 的既有长文本警告单独评估，本变更不重写存量需求。

## 实现记录

- **内核**：`AuditDataSourceProperties` 增加 legacy 表/阈值；YAML 追加 legacy 节点与算法 props；`AuditIdShardingAlgorithm` 支持旧 id 路由 legacy。内核相关 22 个测试通过。
- **迁移**：V21 重命名旧表、创建 4 张分片、去掉自增；`SchemaMigratorTest` 改为 21 迁移/86 表，新增旧数据留存 legacy 的迁移用例，3 个测试通过。
- **读路径**：monitor/system 的 `OperateLogMapper` 移到 `infrastructure.audit.mapper`，新增 `AuditMyBatisConfig`；主/审计工厂分别显式绑定；fail closed 数据源与 Mapper 绑定测试通过。`AuditReadIT` 用真实 Mapper 验证 legacy + 4 分片合并读取与按时间删除，2 个用例通过。
- **回归**：kernel/db-init/monitor/system 全量测试通过（system 130 个），全仓 `package` 成功。
- **配置**：8 个服务默认 `iboot.audit.enabled=false`，`dev-init.sh` 与 Docker `app-env` 默认打开；worker-id 1..8，legacy 阈值 10^12。
- **授权/脚本**：grant 矩阵改为 4 张分片（system/monitor 另有 legacy DELETE）；smoke 与权限脚本改为分片表；`bash -n` 与 tsv 结构校验通过。
- **文档**：docs 07/23 中英文更新，`check_docs_i18n.py` 通过；ROADMAP 标注实现完成、切换待执行。
- **6.3 维护窗口演练（2026-12-02）**：因 Docker Desktop 对 `/certs` 只读挂载内的文件挂载报 `read-only file system`，后端容器无法启动；改用同一套 Compose 中间件 + `dev-init.sh` 宿主服务 + Vite 门户。8 个服务均打印审计分片数据源已启用（worker-id 1..8），V21 生成 4 分片 + legacy。登录、文件上传触发审计、日志列表/详情/导出、dashboard、statistics、清理全部通过；9 项断言通过。
- **6.4 回滚演练（2026-12-02）**：停止宿主服务后执行分片并回 legacy、删除分片、恢复 `sys_operate_log` 并重置自增；以 `IBOOT_AUDIT_ENABLED=false` 启动。旧记录 `rollback-old` 在日志页与详情可见，dashboard/statistics 正常，新上传落入单表（9→10）；8 项断言通过。
- **恢复分片状态**：删除本次演练产生的测试行、仅保留 `rollback-old`；手动执行与 V21 相同的前向迁移并重新应用分片授权；以审计开启重启。最终校验通过：日志页可见旧记录、新上传落入分片（分片 1 行 + legacy 1 行），8 个服务健康。
- **环境说明**：`dev-init.sh` 增加 `--skip-init` 用于回滚演练；Compose 的 `IBOOT_AUDIT_ENABLED` 改为可被环境变量覆盖。当前完整开发栈仍在运行，可用 `scripts/dev-init.sh --stop` 停止后端与门户，`--down` 移除中间件容器。
