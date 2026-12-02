-- 操作日志分片：保留旧表为 legacy 过渡节点，新建 4 张哈希分片表。
--
-- 旧表继续承载迁移前的记录，ShardingSphere 通过 legacy-max-id 阈值把旧 id 路由到它；
-- 新记录由 Snowflake 生成主键，按 MurmurHash3 写入 sys_operate_log_0..3。
-- 分片表的 id 不能自增；主键由审计数据源生成。

RENAME TABLE `sys_operate_log` TO `sys_operate_log_legacy`;

CREATE TABLE `sys_operate_log_0` LIKE `sys_operate_log_legacy`;
CREATE TABLE `sys_operate_log_1` LIKE `sys_operate_log_legacy`;
CREATE TABLE `sys_operate_log_2` LIKE `sys_operate_log_legacy`;
CREATE TABLE `sys_operate_log_3` LIKE `sys_operate_log_legacy`;

ALTER TABLE `sys_operate_log_0` MODIFY `id` bigint NOT NULL COMMENT '日志 ID';
ALTER TABLE `sys_operate_log_1` MODIFY `id` bigint NOT NULL COMMENT '日志 ID';
ALTER TABLE `sys_operate_log_2` MODIFY `id` bigint NOT NULL COMMENT '日志 ID';
ALTER TABLE `sys_operate_log_3` MODIFY `id` bigint NOT NULL COMMENT '日志 ID';
