-- LLM Wiki 知识编译层：页面、不可变版本、来源、双向链接与文档级编译任务。
--
-- MySQL 为权威存储；页面状态 DRAFT/PUBLISHED/STALE，仅 PUBLISHED 页面可索引与检索。
-- 来源表按 (page_id, doc_id, chunk_index) 记录出处，用于增量重编译与权限交集过滤。

CREATE TABLE `ai_wiki_page` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Wiki页面ID',
  `kb_id` bigint NOT NULL COMMENT '知识库ID',
  `slug` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '页面slug，同知识库内唯一',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '页面标题',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '状态：DRAFT/PUBLISHED/STALE',
  `latest_revision_no` int NOT NULL DEFAULT '0' COMMENT '最新版本号',
  `published_revision_no` int DEFAULT NULL COMMENT '当前已发布版本号',
  `published_by` bigint DEFAULT NULL COMMENT '发布/回滚操作人用户ID',
  `published_at` datetime DEFAULT NULL COMMENT '发布时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bigint NOT NULL DEFAULT '0' COMMENT '逻辑删除：0-未删除，删除时置为ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wiki_page_slug` (`kb_id`, `slug`, `deleted`),
  KEY `idx_wiki_page_status` (`kb_id`, `status`, `deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Wiki 页面';

CREATE TABLE `ai_wiki_page_revision` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '页面版本ID',
  `page_id` bigint NOT NULL COMMENT '页面ID',
  `revision_no` int NOT NULL COMMENT '版本序号，从1递增',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '版本标题',
  `summary` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '页面摘要',
  `body` mediumtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '由已校验主张渲染的正文',
  `claims_json` mediumtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '结构化主张及来源JSON',
  `links_json` text COLLATE utf8mb4_unicode_ci COMMENT '页面链接JSON',
  `model` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '编译模型标识',
  `prompt_version` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '编译提示词版本',
  `prompt_tokens` int NOT NULL DEFAULT '0' COMMENT '编译输入token',
  `completion_tokens` int NOT NULL DEFAULT '0' COMMENT '编译输出token',
  `rollback_from_revision_id` bigint DEFAULT NULL COMMENT '回滚来源版本ID',
  `created_by` bigint DEFAULT NULL COMMENT '创建人用户ID；编译任务为空表示系统',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wiki_revision_no` (`page_id`, `revision_no`),
  KEY `idx_wiki_revision_page` (`page_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Wiki 页面版本';

CREATE TABLE `ai_wiki_page_source` (
  `page_id` bigint NOT NULL COMMENT '页面ID',
  `doc_id` bigint NOT NULL COMMENT '来源文档ID',
  `chunk_index` int NOT NULL COMMENT '来源分块序号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`page_id`, `doc_id`, `chunk_index`),
  KEY `idx_wiki_source_doc` (`doc_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Wiki 页面来源';

CREATE TABLE `ai_wiki_link` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '链接ID',
  `from_page_id` bigint NOT NULL COMMENT '来源页面ID',
  `target_slug` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '目标页面slug',
  `target_page_id` bigint DEFAULT NULL COMMENT '解析后的目标页面ID',
  `relation` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'related' COMMENT '关系类型',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wiki_link` (`from_page_id`, `target_slug`, `relation`),
  KEY `idx_wiki_link_target` (`target_page_id`),
  KEY `idx_wiki_link_slug` (`target_slug`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Wiki 页面链接';

CREATE TABLE `ai_wiki_compile_job` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编译任务ID',
  `kb_id` bigint NOT NULL COMMENT '知识库ID',
  `doc_id` bigint NOT NULL COMMENT '文档ID',
  `trigger_type` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '触发类型：DOCUMENT_READY/REINDEX/MANUAL',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '状态：PENDING/RUNNING/COMPLETED/FAILED',
  `attempts` int NOT NULL DEFAULT '0' COMMENT '已尝试次数',
  `next_attempt_at` datetime DEFAULT NULL COMMENT '下次重试时间',
  `error_code` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '失败原因码',
  `error_message` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '失败说明',
  `prompt_tokens` int NOT NULL DEFAULT '0' COMMENT '编译输入token',
  `completion_tokens` int NOT NULL DEFAULT '0' COMMENT '编译输出token',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_wiki_job_claim` (`status`, `next_attempt_at`),
  KEY `idx_wiki_job_doc` (`doc_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Wiki 编译任务';

-- 知识编译入口、审阅与重编译权限；普通问答沿用 ai:kb:query，不要求额外权限。
INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9820, '知识编译', 9800, 'C', '/ai/wiki', 'ai/WikiView', 'ai:wiki:query',
        'document', 8, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9821, 'Wiki 查询', 9820, 'F', NULL, NULL, 'ai:wiki:query',
        NULL, 1, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9822, 'Wiki 发布回滚', 9820, 'F', NULL, NULL, 'ai:wiki:manage',
        NULL, 2, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_menu` (`id`, `menu_name`, `parent_id`, `menu_type`, `path`, `component`, `permission`,
                        `icon`, `order_num`, `is_frame`, `is_cache`, `visible`, `status`, `create_by`, `deleted`)
VALUES (9823, 'Wiki 编译任务', 9820, 'F', NULL, NULL, 'ai:wiki:manage',
        NULL, 3, 0, 1, 1, 1, 'system', 0);

INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
VALUES (1, 9820), (1, 9821), (1, 9822), (1, 9823);
