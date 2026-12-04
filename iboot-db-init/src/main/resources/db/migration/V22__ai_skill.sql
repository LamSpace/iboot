-- AI 技能库：用户技能入库，内置技能继续随 classpath 分发。
--
-- 全局技能走两阶段治理（审核 APPROVED、发布 PUBLISHED），私有技能不入审核队列；
-- 运行记录新增 skill_ids_json，保存本次运行实际使用的技能标识，供审计与回放。

CREATE TABLE `ai_skill` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '技能ID',
  `content` mediumtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SKILL.md 全文',
  `name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '技能名称，取自 frontmatter',
  `description` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '技能描述，取自 frontmatter',
  `visibility` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '可见性：GLOBAL/PRIVATE',
  `owner_id` bigint NOT NULL COMMENT '创建者用户ID',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '状态：DRAFT/PENDING/APPROVED/REJECTED/PUBLISHED/SUSPENDED',
  `reviewer_id` bigint DEFAULT NULL COMMENT '审核人用户ID',
  `reviewed_at` datetime DEFAULT NULL COMMENT '审核时间',
  `review_comment` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '审核结论',
  `publisher_id` bigint DEFAULT NULL COMMENT '发布人用户ID',
  `published_at` datetime DEFAULT NULL COMMENT '发布时间',
  `suspended_by` bigint DEFAULT NULL COMMENT '下架操作人用户ID',
  `suspended_at` datetime DEFAULT NULL COMMENT '下架时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bigint NOT NULL DEFAULT '0' COMMENT '逻辑删除：0-未删除，删除时置为ID',
  PRIMARY KEY (`id`),
  KEY `idx_skill_available` (`visibility`, `status`, `deleted`),
  KEY `idx_skill_owner` (`owner_id`, `visibility`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 技能';

ALTER TABLE `ai_agent_run`
    ADD COLUMN `skill_ids_json` text COLLATE utf8mb4_unicode_ci DEFAULT NULL
        COMMENT '本次运行使用的技能标识 JSON 数组' AFTER `steps_json`;

-- 技能库入口与五个权限按钮；审核、发布角色需要同时具备 ai:skill:use 才能进入页面。
INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9807, '技能库', 9800, 'C', '/ai/skills', 'ai/SkillLibraryView', 'ai:skill:use',
        'collection', 6, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9808, '技能查询', 9807, 'F', NULL, NULL, 'ai:skill:use',
        NULL, 1, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9809, '技能创建', 9807, 'F', NULL, NULL, 'ai:skill:create',
        NULL, 2, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9810, '技能审核', 9807, 'F', NULL, NULL, 'ai:skill:review',
        NULL, 3, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9811, '技能发布', 9807, 'F', NULL, NULL, 'ai:skill:publish',
        NULL, 4, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9812, '技能管理', 9807, 'F', NULL, NULL, 'ai:skill:manage',
        NULL, 5, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
VALUES (1, 9807), (1, 9808), (1, 9809), (1, 9810), (1, 9811), (1, 9812);
