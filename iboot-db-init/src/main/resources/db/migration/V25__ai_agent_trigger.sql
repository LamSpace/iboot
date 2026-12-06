-- A4b 声明式智能体触发：业务服务上报事件，AI 以发起用户身份异步执行只读运行。
--
-- event_id 由调用方按业务事实生成，唯一约束保证重复提交或重试只产生一次运行；
-- result_text 只保存截断后的最终输出，不保存 Prompt 变量原值或任何令牌。
-- 表所有者是 iboot-ai。

CREATE TABLE `ai_agent_trigger_run` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '触发ID',
  `event_id` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '幂等键',
  `source` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '业务来源：workflow/job',
  `event` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '触发事件',
  `source_ref` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '业务引用：申请ID/任务ID等',
  `agent_id` bigint NOT NULL COMMENT '目标智能体ID',
  `user_id` bigint NOT NULL COMMENT '发起用户ID',
  `run_id` bigint DEFAULT NULL COMMENT 'ai_agent_run 运行ID',
  `status` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'RECEIVED/RUNNING/COMPLETED/FAILED/SKIPPED',
  `result_text` text COLLATE utf8mb4_unicode_ci COMMENT '最终输出（截断后）',
  `error_code` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '失败原因码',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `finished_at` datetime DEFAULT NULL COMMENT '结束时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_trigger_event` (`event_id`),
  KEY `idx_trigger_source` (`source`, `source_ref`, `create_time`),
  KEY `idx_trigger_user` (`user_id`, `create_time`),
  KEY `idx_trigger_run` (`run_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='智能体触发运行';
