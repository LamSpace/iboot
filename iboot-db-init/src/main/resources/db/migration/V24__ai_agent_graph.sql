-- A3 智能体图编排：独立图运行检查点。
--
-- 图定义由代码注册，本表只保存运行状态；Agent 节点产生的子运行仍写入 ai_agent_run，
-- nodes_json 中保留子运行 ID 供审计关联。表所有者是 iboot-ai。

CREATE TABLE `ai_agent_graph_run` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '图运行ID',
  `graph_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '注册图名称',
  `user_id` bigint NOT NULL COMMENT '发起用户ID',
  `input_text` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '图输入文本',
  `status` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'RUNNING/PENDING_APPROVAL/EXECUTING/COMPLETED/REJECTED/EXPIRED/FAILED',
  `current_node` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '当前节点；完成时为空',
  `nodes_json` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '节点状态 JSON：类型、状态、尝试次数、输出摘要、子运行ID、错误码',
  `outputs_json` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '节点输出 JSON（裁剪后）',
  `pending_tool` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '待确认写工具名',
  `pending_args_json` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '待确认参数 JSON',
  `pending_args_digest` char(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '待确认参数 SHA-256',
  `pending_expires_at` datetime DEFAULT NULL COMMENT '待确认过期时间',
  `max_attempts` int NOT NULL DEFAULT '3' COMMENT '单节点最大尝试次数',
  `error_code` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '失败原因码',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `finished_at` datetime DEFAULT NULL COMMENT '结束时间',
  PRIMARY KEY (`id`),
  KEY `idx_graph_run_user_time` (`user_id`,`create_time`),
  KEY `idx_graph_run_pending` (`status`,`pending_expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='智能体图运行';
