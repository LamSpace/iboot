-- A4b-2b：记录触发主体类型，区分用户触发与服务主体触发
ALTER TABLE `ai_agent_trigger_run`
  ADD COLUMN `principal_type` varchar(16) NOT NULL DEFAULT 'user'
    COMMENT '主体类型：user/service' AFTER `user_id`,
  ADD COLUMN `principal_id` varchar(64) DEFAULT NULL
    COMMENT '服务主体客户端标识；用户主体为空' AFTER `principal_type`;
