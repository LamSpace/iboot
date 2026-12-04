-- MCP 客户端：外部 MCP 服务登记、工具发现快照与动态注册。
--
-- 认证令牌不落库：只保存请求头名称、前缀与环境变量名，连接时从环境变量解析。
-- 工具发现结果保存在 tools_json，允许工具与显式只读工具由管理员按服务维护。

CREATE TABLE `ai_mcp_server` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'MCP服务ID',
  `name` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '服务短名，用于工具名前缀',
  `url` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'MCP服务地址，仅HTTP(S)',
  `transport` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '传输方式：SSE/STREAMABLE_HTTP',
  `enabled` tinyint NOT NULL DEFAULT '0' COMMENT '是否启用：0-停用，1-启用',
  `headers_json` text COLLATE utf8mb4_unicode_ci COMMENT '非敏感请求头 JSON',
  `auth_header_name` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '认证头名称',
  `auth_env_var` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '保存认证令牌的环境变量名',
  `auth_prefix` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '认证头前缀，如 Bearer ',
  `allowed_tools_json` text COLLATE utf8mb4_unicode_ci COMMENT '允许暴露的工具名 JSON 数组',
  `read_only_tools_json` text COLLATE utf8mb4_unicode_ci COMMENT '显式只读工具名 JSON 数组',
  `tools_json` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '最近一次工具发现快照 JSON',
  `tools_updated_at` datetime DEFAULT NULL COMMENT '工具快照更新时间',
  `last_check_at` datetime DEFAULT NULL COMMENT '最近检查时间',
  `last_error` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '最近检查错误',
  `request_timeout_seconds` int NOT NULL DEFAULT '30' COMMENT '单次调用超时秒数',
  `created_by` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bigint NOT NULL DEFAULT '0' COMMENT '逻辑删除：0-未删除，删除时置为ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_mcp_name` (`name`, `deleted`),
  KEY `idx_mcp_enabled` (`enabled`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='MCP 服务';

-- MCP 服务入口、治理按钮与运行期使用权限；审核/运维角色需同时具备 ai:mcp:manage 才能进入页面。
INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9813, 'MCP 服务', 9800, 'C', '/ai/mcp-servers', 'ai/McpServerView', 'ai:mcp:manage',
        'connection', 7, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9814, 'MCP 查询', 9813, 'F', NULL, NULL, 'ai:mcp:manage',
        NULL, 1, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9815, 'MCP 新增', 9813, 'F', NULL, NULL, 'ai:mcp:manage',
        NULL, 2, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9816, 'MCP 修改', 9813, 'F', NULL, NULL, 'ai:mcp:manage',
        NULL, 3, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9817, 'MCP 删除', 9813, 'F', NULL, NULL, 'ai:mcp:manage',
        NULL, 4, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9818, 'MCP 刷新', 9813, 'F', NULL, NULL, 'ai:mcp:manage',
        NULL, 5, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9819, 'MCP 工具使用', 9813, 'F', NULL, NULL, 'ai:mcp:use',
        NULL, 6, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
VALUES (1, 9813), (1, 9814), (1, 9815), (1, 9816), (1, 9817), (1, 9818), (1, 9819);
