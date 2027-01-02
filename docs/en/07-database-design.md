# 07 Database Design

> Language: [English](./07-database-design.md) · [中文](../zh/07-数据库设计.md)

## Table of Contents

1. [Database Overview](#database-overview)
2. [Flyway Database Migrations](#flyway-database-migrations)
3. [Table Structure Design](#table-structure-design)
4. [Table Relationships](#table-relationships)
5. [Index Design](#index-design)
6. [Data Dictionary](#data-dictionary)

## Database Overview

### 7.1 Database Configuration

| Configuration | Value |
|--------|------|
| Database type | MySQL 8.x |
| Character set | utf8mb4 |
| Collation | utf8mb4_unicode_ci |
| Storage engine | InnoDB |

### 7.2 Database Naming Conventions

- Database name: `iboot`
- Table names: `sys_<module>_<entity>`, using lowercase letters and underscores
- Column names: lowercase letters and underscores
- Primary key: always `id`
- Index: `idx_<column>`
- Unique index: `uk_<column>`

### 7.3 Common Columns

All business tables contain these common columns:

| Column | Type | Description |
|--------|------|------|
| create_by | varchar(64) | Creator |
| create_time | datetime | Creation time |
| update_by | varchar(64) | Updater |
| update_time | datetime | Update time |
| deleted | tinyint(1) | Logical delete flag (0-not deleted, 1-deleted) |

### 7.3.1 Single Database and Table-Level Ownership

Phase 2 once split the system into seven schemas by service. After the database consolidation, all
services share **one database `iboot`**, and write boundaries are expressed by table-level conventions:

| Table group | Owning service | Main tables |
|---|---|---|
| System and organization | `iboot-system` | `sys_user`, `sys_role`, `sys_menu`, `sys_dept`, `sys_post`, `sys_dict_*`, `sys_config` |
| Audit | `iboot-monitor` | `sys_operate_log`, `sys_login_log` |
| Files | `iboot-file` | `sys_file` |
| Messages and notifications | `iboot-notify` | `sys_message*`, `sys_notice*`, `sys_notification_delivery` |
| Scheduling and backup | `iboot-job` | `sys_job`, `sys_job_log`, `QRTZ_*`, `db_backup_record`, `db_restore_record` |
| Approval | `iboot-workflow` | `ACT_*`, `FLW_RU_*`, `biz_leave_application` |
| Approval quota | `iboot-system` | `sys_user_leave_quota`, `sys_leave_quota_log`, `sys_leave_quota_transfer` |
| Distributed transactions | Written jointly by all Seata participants | `undo_log` (single-database transition form; one per schema after splitting) |
| AI workbench | `iboot-ai` | `ai_knowledge_base`, `ai_document*`, `ai_wiki*`, `ai_agent*`, `ai_skill`, `ai_mcp_server`, `ai_agent_graph_run` |

Rules:

- Each table has exactly one owner; non-owners may only **read** the registered tables and columns and must not write or change the structure.
- The only registered write exceptions are the auth service updating the last-login information in `sys_user`, inserting `sys_user` during registration, services writing to audit tables, and Seata participants writing `undo_log`.
- Cross-table reads no longer need a schema prefix; the contract is in §11.12 of `docs/zh/23`.
- Structure and seed data are managed centrally by `iboot-db-init`; service processes do not run migrations.

> `iboot_restore_drill` is an isolated restore drill database created by the backup service during a
> drill. It is dropped and recreated each time and must never point at the business database `iboot`.

## Flyway Database Migrations

### 7.4 Migration Execution

Service processes **do not run Flyway**. Migrations are executed by the one-off task `iboot-db-init`
through `SchemaMigrator`:

| Configuration | Value |
|------|-----|
| Migration location | `iboot-db-init/src/main/resources/db/migration/` |
| Service-side configuration | `spring.flyway.enabled=false` |
| Baseline | `baselineOnMigrate(true)`, `baselineVersion("0")` |
| Clean | `cleanDisabled(true)` |

All services share the `iboot` database, but each table has exactly one owner. New tables or columns
are added only to `iboot-db-init`; service modules do not maintain `db/migration/`.

### 7.5 Migration Script Naming Conventions

- Versioned migrations: `V<increasing integer>__<snake_case>.sql`, for example `V17__sentinel_dashboard_https.sql`
- Do not use dotted versions, timestamp versions or `R__` repeatable scripts; seed data lives in `V1__baseline.sql`
- The historical V1.x / V2.x lists have been squashed and are no longer templates for new migrations

### 7.6 Migration Script List (V1–V17)

| Version | Content |
|------|------|
| V1 | `baseline`: core tables, menu/role/dictionary seeds, Flowable `ACT_*` and `FLW_RU_BATCH*` tables |
| V2 | Operations console configuration |
| V3 | Fix seed data encoding |
| V4 | Approval notification outbox |
| V5 | Leave quota, `undo_log` |
| V6 | Quota transfer (TCC) |
| V7 | Rename MinIO to Silo |
| V8 | Change the default storage type to Silo |
| V9 | Tempo monitoring menu |
| V10 | Remove the performance monitoring menu |
| V11 | Governance console menu |
| V12 | Configuration groups |
| V13 | Personal access tokens |
| V14 | PAT scope |
| V15 | Operation log authentication method |
| V16 | Observability console HTTPS addresses |
| V17 | Sentinel Dashboard HTTPS |

> The early service-split V1.x / V2.x lists, together with the V21/V22 backup and operations menu
> changes, have been squashed into the V1 baseline or later versions; the actual files under
> `iboot-db-init` are authoritative.

### 7.7 Baseline DDL

The baseline DDL is in
[`V1__baseline.sql`](../../iboot-db-init/src/main/resources/db/migration/V1__baseline.sql).
The table-structure sections below describe column semantics by domain; if they differ from the
migration file, the migration file wins.

### 7.8 Seed Data

Menu, role, dictionary and system-parameter seed data all live in `V1__baseline.sql`; `R__` repeatable
scripts are no longer used. New seeds prefer appended versioned migrations to avoid conflicts with
existing data.

### 7.9 Migration History Query

```sql
SELECT * FROM flyway_schema_history ORDER BY installed_on DESC;
```

| Column | Description |
|------|------|
| installed_rank | Installation rank |
| version | Version number |
| description | Description |
| type | Type (V/R/U) |
| script | Script file name |
| checksum | Checksum |
| success | Whether it succeeded |
| installed_on | Installation time |

## Table Structure Design

### 7.4 System Management Module

#### 7.4.1 User Table (sys_user)

Stores system user information.

```sql
CREATE TABLE `sys_user` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT 'User ID',
  `username` varchar(30) NOT NULL COMMENT 'Username',
  `password` varchar(100) NOT NULL COMMENT 'Password (BCrypt)',
  `nickname` varchar(30) DEFAULT NULL COMMENT 'Nickname',
  `email` varchar(50) DEFAULT NULL COMMENT 'Email',
  `phone` varchar(11) DEFAULT NULL COMMENT 'Phone',
  `gender` tinyint(1) DEFAULT 0 COMMENT 'Gender (0-unknown, 1-male, 2-female)',
  `avatar` varchar(255) DEFAULT NULL COMMENT 'Avatar URL',
  `user_type` tinyint(4) DEFAULT 2 COMMENT 'User type (1-system user, 2-regular user)',
  `dept_id` bigint(20) DEFAULT NULL COMMENT 'Department ID',
  `status` tinyint(4) DEFAULT 1 COMMENT 'Status (0-disabled, 1-normal)',
  `login_ip` varchar(50) DEFAULT NULL COMMENT 'Last login IP',
  `login_time` datetime DEFAULT NULL COMMENT 'Last login time',
  `create_by` varchar(64) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime DEFAULT NULL COMMENT 'Creation time',
  `update_by` varchar(64) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT NULL COMMENT 'Update time',
  `deleted` tinyint(1) DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(512) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  KEY `idx_dept_id` (`dept_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='System user table';
```

**Column descriptions:**

| Column | Type | Required | Default | Description |
|------|------|------|--------|------|
| id | bigint | Yes | Auto-increment | Primary key |
| username | varchar(30) | Yes | - | Login account, unique |
| password | varchar(100) | Yes | - | BCrypt password |
| nickname | varchar(30) | No | NULL | Display nickname |
| email | varchar(50) | No | NULL | Email address |
| phone | varchar(11) | No | NULL | Phone number |
| gender | tinyint(1) | No | 0 | 0-unknown, 1-male, 2-female |
| avatar | varchar(255) | No | NULL | Avatar address |
| user_type | tinyint(4) | No | 2 | 1-system user, 2-regular user |
| dept_id | bigint(20) | No | NULL | Department ID |
| status | tinyint(4) | No | 1 | 0-disabled, 1-normal |
| login_ip | varchar(50) | No | NULL | Last login IP |
| login_time | datetime | No | NULL | Last login time |
| remark | varchar(512) | No | NULL | Remark |

#### 7.4.2 Role Table (sys_role)

Stores role information.

```sql
CREATE TABLE `sys_role` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT 'Role ID',
  `role_name` varchar(30) NOT NULL COMMENT 'Role name',
  `role_code` varchar(50) NOT NULL COMMENT 'Role code',
  `role_sort` int(11) DEFAULT 0 COMMENT 'Sort order',
  `data_scope` tinyint(4) DEFAULT 1 COMMENT 'Data scope',
  `status` tinyint(4) DEFAULT 1 COMMENT 'Status',
  `create_by` varchar(64) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime DEFAULT NULL COMMENT 'Creation time',
  `update_by` varchar(64) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT NULL COMMENT 'Update time',
  `deleted` tinyint(1) DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(512) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_code` (`role_code`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='System role table';
```

**Data scope values:**

| Value | Description |
|------|------|
| 1 | All data scope |
| 2 | Custom data scope |
| 3 | Own department data scope |
| 4 | Own department and below data scope |
| 5 | Self-only data scope |

#### 7.4.3 Menu Table (sys_menu)

Stores menu and permission information.

```sql
CREATE TABLE `sys_menu` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT 'Menu ID',
  `menu_name` varchar(64) NOT NULL COMMENT 'Menu name',
  `parent_id` bigint(20) DEFAULT 0 COMMENT 'Parent menu ID',
  `menu_type` tinyint(4) DEFAULT 1 COMMENT 'Menu type',
  `path` varchar(255) DEFAULT NULL COMMENT 'Route path',
  `component` varchar(255) DEFAULT NULL COMMENT 'Component path',
  `permission` varchar(64) DEFAULT NULL COMMENT 'Permission identifier',
  `icon` varchar(64) DEFAULT NULL COMMENT 'Menu icon',
  `order_num` int(11) DEFAULT 0 COMMENT 'Sort order',
  `status` tinyint(4) DEFAULT 1 COMMENT 'Status',
  `visible` tinyint(1) DEFAULT 1 COMMENT 'Whether visible',
  `redirect` varchar(255) DEFAULT NULL COMMENT 'Redirect link',
  `create_by` varchar(64) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime DEFAULT NULL COMMENT 'Creation time',
  `update_by` varchar(64) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT NULL COMMENT 'Update time',
  `deleted` tinyint(1) DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(512) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  KEY `idx_parent_id` (`parent_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='System menu table';
```

**Menu types:**

| Value | Description |
|------|------|
| 1 | Directory |
| 2 | Menu |
| 3 | Button |

#### 7.4.4 Department Table (sys_dept)

Stores department information.

```sql
CREATE TABLE `sys_dept` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT 'Department ID',
  `dept_name` varchar(64) NOT NULL COMMENT 'Department name',
  `parent_id` bigint(20) DEFAULT 0 COMMENT 'Parent department ID',
  `dept_code` varchar(64) DEFAULT NULL COMMENT 'Department code',
  `order_num` int(11) DEFAULT 0 COMMENT 'Sort order',
  `leader` varchar(64) DEFAULT NULL COMMENT 'Leader',
  `phone` varchar(20) DEFAULT NULL COMMENT 'Contact phone',
  `email` varchar(50) DEFAULT NULL COMMENT 'Email',
  `status` tinyint(4) DEFAULT 1 COMMENT 'Status',
  `create_by` varchar(64) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime DEFAULT NULL COMMENT 'Creation time',
  `update_by` varchar(64) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT NULL COMMENT 'Update time',
  `deleted` tinyint(1) DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(512) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  KEY `idx_parent_id` (`parent_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='System department table';
```

#### 7.4.5 Post Table (sys_post)

Stores post information.

```sql
CREATE TABLE `sys_post` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT 'Post ID',
  `post_code` varchar(64) NOT NULL COMMENT 'Post code',
  `post_name` varchar(64) NOT NULL COMMENT 'Post name',
  `post_sort` int(11) DEFAULT 0 COMMENT 'Sort order',
  `status` tinyint(4) DEFAULT 1 COMMENT 'Status',
  `create_by` varchar(64) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime DEFAULT NULL COMMENT 'Creation time',
  `update_by` varchar(64) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT NULL COMMENT 'Update time',
  `deleted` tinyint(1) DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(512) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_post_code` (`post_code`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='System post table';
```

#### 7.4.6 Dictionary Type Table (sys_dict_type)

Stores dictionary type information.

```sql
CREATE TABLE `sys_dict_type` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT 'Dictionary type ID',
  `dict_name` varchar(64) NOT NULL COMMENT 'Dictionary type name',
  `dict_type` varchar(64) NOT NULL COMMENT 'Dictionary type identifier',
  `status` tinyint(4) DEFAULT 1 COMMENT 'Status',
  `create_by` varchar(64) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime DEFAULT NULL COMMENT 'Creation time',
  `update_by` varchar(64) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT NULL COMMENT 'Update time',
  `deleted` tinyint(1) DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(512) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dict_type` (`dict_type`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Dictionary type table';
```

#### 7.4.7 Dictionary Data Table (sys_dict_data)

Stores dictionary data items.

```sql
CREATE TABLE `sys_dict_data` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT 'Dictionary data ID',
  `dict_sort` int(11) DEFAULT 0 COMMENT 'Sort order',
  `dict_label` varchar(64) DEFAULT NULL COMMENT 'Dictionary label',
  `dict_value` varchar(64) DEFAULT NULL COMMENT 'Dictionary value',
  `dict_type_id` bigint(20) DEFAULT NULL COMMENT 'Dictionary type ID',
  `css_class` varchar(128) DEFAULT NULL COMMENT 'Style class',
  `list_class` varchar(128) DEFAULT NULL COMMENT 'List display style',
  `is_default` tinyint(1) DEFAULT 0 COMMENT 'Whether default',
  `status` tinyint(4) DEFAULT 1 COMMENT 'Status',
  `create_by` varchar(64) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime DEFAULT NULL COMMENT 'Creation time',
  `update_by` varchar(64) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT NULL COMMENT 'Update time',
  `deleted` tinyint(1) DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(512) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  KEY `idx_dict_type_id` (`dict_type_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Dictionary data table';
```

### 7.5 Association Tables

#### 7.5.1 User-Role Association Table (sys_user_role)

Stores user-role associations.

```sql
CREATE TABLE `sys_user_role` (
  `user_id` bigint(20) NOT NULL COMMENT 'User ID',
  `role_id` bigint(20) NOT NULL COMMENT 'Role ID',
  PRIMARY KEY (`user_id`, `role_id`),
  KEY `idx_role_id` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='User-role association table';
```

#### 7.5.2 Role-Menu Association Table (sys_role_menu)

Stores role-menu associations.

```sql
CREATE TABLE `sys_role_menu` (
  `role_id` bigint(20) NOT NULL COMMENT 'Role ID',
  `menu_id` bigint(20) NOT NULL COMMENT 'Menu ID',
  PRIMARY KEY (`role_id`, `menu_id`),
  KEY `idx_menu_id` (`menu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Role-menu association table';
```

#### 7.5.3 Role-Department Association Table (sys_role_dept)

Stores role-department associations (used for custom data scope).

```sql
CREATE TABLE `sys_role_dept` (
  `role_id` bigint(20) NOT NULL COMMENT 'Role ID',
  `dept_id` bigint(20) NOT NULL COMMENT 'Department ID',
  PRIMARY KEY (`role_id`, `dept_id`),
  KEY `idx_dept_id` (`dept_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Role-department association table';
```

#### 7.5.4 User-Post Association Table (sys_user_post)

Stores user-post associations.

```sql
CREATE TABLE `sys_user_post` (
  `user_id` bigint(20) NOT NULL COMMENT 'User ID',
  `post_id` bigint(20) NOT NULL COMMENT 'Post ID',
  PRIMARY KEY (`user_id`, `post_id`),
  KEY `idx_post_id` (`post_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='User-post association table';
```

### 7.6 Logging Module

#### 7.6.1 Login Log Table (sys_login_log)

Stores user login logs.

```sql
CREATE TABLE `sys_login_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Log ID',
  `username` varchar(50) NOT NULL COMMENT 'Username',
  `dept_id` bigint DEFAULT NULL COMMENT 'Login user department ID',
  `ip_address` varchar(50) DEFAULT NULL COMMENT 'Login IP',
  `login_location` varchar(255) DEFAULT NULL COMMENT 'Login location',
  `browser` varchar(50) DEFAULT NULL COMMENT 'Browser',
  `os` varchar(50) DEFAULT NULL COMMENT 'Operating system',
  `status` tinyint NOT NULL COMMENT 'Login status: 0-failed, 1-success',
  `message` varchar(255) DEFAULT NULL COMMENT 'Message',
  `login_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Login time',
  `deleted` tinyint NOT NULL DEFAULT 0 COMMENT 'Delete flag: 0-not deleted, 1-deleted',
  PRIMARY KEY (`id`),
  KEY `idx_username` (`username`),
  KEY `idx_login_time` (`login_time`),
  KEY `idx_login_dept_id` (`dept_id`),
  KEY `idx_deleted` (`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Login log table';
```

#### 7.6.2 Operation Log Table (sys_operate_log)

Stores user operation logs. Since V21 the logical table `sys_operate_log` is carried by four
hash shards, and records written before the migration remain in the read-only
`sys_operate_log_legacy`. Old ids route to legacy; new Snowflake ids route to the shards by
MurmurHash3. The physical shard `id` is no longer auto-increment; the audit data source
generates it. Legacy keeps `AUTO_INCREMENT`.

Shard DDL (all four tables share the same structure):

```sql
CREATE TABLE `sys_operate_log_0` (
  `id` bigint NOT NULL COMMENT 'Log ID',
  `title` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Module title',
  `business_type` tinyint DEFAULT NULL COMMENT 'Business type: 0-other, 1-insert, 2-update, 3-delete',
  `method` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Method name',
  `request_method` varchar(10) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Request method',
  `operator_type` tinyint DEFAULT NULL COMMENT 'Operator type: 0-other, 1-backend, 2-mobile',
  `operator_name` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Operator',
  `dept_name` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Department name',
  `dept_id` bigint DEFAULT NULL COMMENT 'Operator department ID',
  `url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Request URL',
  `ip` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Host address',
  `location` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Operation location',
  `param` text COLLATE utf8mb4_unicode_ci COMMENT 'Request parameters',
  `result` text COLLATE utf8mb4_unicode_ci COMMENT 'Response parameters',
  `status` tinyint NOT NULL COMMENT 'Operation status: 0-failure, 1-success',
  `error_msg` text COLLATE utf8mb4_unicode_ci COMMENT 'Error message',
  `operate_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Operation time',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT 'Deleted flag: 0-no, 1-yes',
  `cost_time` bigint DEFAULT NULL COMMENT 'Duration (milliseconds)',
  `auth_type` varchar(16) NOT NULL DEFAULT 'SESSION' COMMENT 'Auth type: SESSION/PAT',
  PRIMARY KEY (`id`),
  KEY `idx_operator_name` (`operator_name`),
  KEY `idx_operate_time` (`operate_time`),
  KEY `idx_operate_dept_id` (`dept_id`),
  KEY `idx_deleted` (`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Operation log shard';
```

- Logical table: `sys_operate_log`, not a physical table; routed by ShardingSphere.
- Hash shards: `sys_operate_log_0..3`, four identical tables.
- Transitional node: `sys_operate_log_legacy`, pre-migration records, read-only; kept for one
  release/retention cycle, then retired with the runbook in the microservice foundation guide
  (section 11.10; no backfill by default).
- Writers: eight services through the kernel audit data source; only system/monitor may update
  or delete.
- Readers: the monitor log page and system dashboard/statistics; queries and exports cover all
  four shards and legacy.
- Backups: `tableStats` will contain `sys_operate_log_0..3` and `sys_operate_log_legacy`;
  `scripts/regress/golden/job-equivalence.json` is a historical backup record and is not
  re-recorded for sharding.

### 7.7 File Management Module

#### 7.7.1 File Information Table (sys_file)

Stores file information.

```sql
CREATE TABLE `sys_file` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'File ID',
  `file_name` varchar(255) NOT NULL COMMENT 'Original file name',
  `file_path` varchar(500) NOT NULL COMMENT 'Storage path',
  `file_size` bigint NOT NULL DEFAULT 0 COMMENT 'File size (bytes)',
  `file_type` varchar(100) DEFAULT NULL COMMENT 'MIME type',
  `file_ext` varchar(50) DEFAULT NULL COMMENT 'File extension',
  `file_category` varchar(100) DEFAULT NULL COMMENT 'File category',
  `dept_id` bigint DEFAULT NULL COMMENT 'Uploader department ID',
  `upload_by` varchar(50) DEFAULT NULL COMMENT 'Uploader',
  `upload_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Upload time',
  `create_by` varchar(50) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_by` varchar(50) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  `deleted` tinyint NOT NULL DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(500) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  KEY `idx_file_name` (`file_name`),
  KEY `idx_file_category` (`file_category`),
  KEY `idx_file_dept_id` (`dept_id`),
  KEY `idx_upload_by` (`upload_by`),
  KEY `idx_upload_time` (`upload_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='File information table';
```

### 7.8 System Configuration Module

#### 7.8.1 Parameter Configuration Table (sys_config)

Stores system parameter configuration.

```sql
CREATE TABLE `sys_config` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Parameter ID',
  `config_name` varchar(100) NOT NULL COMMENT 'Parameter name',
  `config_key` varchar(100) NOT NULL COMMENT 'Parameter key',
  `config_value` varchar(500) NOT NULL COMMENT 'Parameter value',
  `config_type` tinyint NOT NULL DEFAULT 0 COMMENT 'Configuration type: 0-default, 1-system',
  `config_group` varchar(50) NOT NULL DEFAULT 'other' COMMENT 'Parameter group code',
  `create_by` varchar(50) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_by` varchar(50) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  `deleted` tinyint NOT NULL DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(500) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_config_key` (`config_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Parameter configuration table';
```

The values and display names of `config_group` are maintained by the `sys_config_group` dictionary,
currently `basic`, `message`, `storage`, `monitor`, `console` and `other`; unmatched configurations
fall into `other`.

**Built-in system flag:**

| Value | Description |
|------|------|
| 0 | Default |
| 1 | System |

### 7.9 Scheduled Job Module

#### 7.9.1 Scheduled Job Table (sys_job)

Stores scheduled job information.

```sql
CREATE TABLE `sys_job` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Job ID',
  `job_name` varchar(64) NOT NULL COMMENT 'Job name',
  `job_group` varchar(64) NOT NULL DEFAULT 'DEFAULT' COMMENT 'Job group name',
  `dept_id` bigint DEFAULT NULL COMMENT 'Creator department ID',
  `invoke_target` varchar(500) NOT NULL COMMENT 'Invocation target string',
  `cron_expression` varchar(255) DEFAULT '' COMMENT 'Cron expression',
  `misfire_policy` tinyint NOT NULL DEFAULT 3 COMMENT 'Misfire policy',
  `concurrent` tinyint NOT NULL DEFAULT 0 COMMENT 'Whether concurrent execution is allowed',
  `status` tinyint NOT NULL DEFAULT 1 COMMENT 'Status',
  `create_by` varchar(64) DEFAULT NULL COMMENT 'Creator',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_by` varchar(64) DEFAULT NULL COMMENT 'Updater',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  `deleted` tinyint NOT NULL DEFAULT 0 COMMENT 'Logical delete flag',
  `remark` varchar(500) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (`id`),
  KEY `idx_job_group` (`job_group`),
  KEY `idx_job_dept_id` (`dept_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Scheduled job table';
```

**Misfire policy:**

| Value | Description |
|------|------|
| 1 | Execute immediately |
| 2 | Execute once |
| 3 | Discard |

**Concurrent execution flag:**

| Value | Description |
|------|------|
| 0 | Forbidden |
| 1 | Allowed |

### Approval Workflow Module

#### Leave Application Table (biz_leave_application)

Stores business data for leave applications, one-to-one with Flowable process instances.

```sql
CREATE TABLE `biz_leave_application` (
  `id`                  BIGINT       NOT NULL AUTO_INCREMENT COMMENT 'Application ID',
  `applicant_id`        BIGINT       NOT NULL COMMENT 'Applicant user ID',
  `approver_id`         BIGINT       NOT NULL COMMENT 'Approver user ID',
  `leave_type`          VARCHAR(20)  NOT NULL COMMENT 'Leave type',
  `start_time`          DATETIME     NOT NULL COMMENT 'Start time',
  `end_time`            DATETIME     NOT NULL COMMENT 'End time',
  `reason`              VARCHAR(500) NOT NULL COMMENT 'Leave reason',
  `status`              VARCHAR(20)  NOT NULL COMMENT 'Status: PENDING/APPROVED/REJECTED',
  `process_instance_id` VARCHAR(64)  NOT NULL COMMENT 'Process instance ID',
  `approve_comment`     VARCHAR(500) NULL COMMENT 'Approval comment or rejection reason',
  `create_by`           VARCHAR(50)  NULL COMMENT 'Creator',
  `create_time`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_by`           VARCHAR(50)  NULL COMMENT 'Updater',
  `update_time`         DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  `deleted`             TINYINT      NOT NULL DEFAULT 0 COMMENT 'Logical delete',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_process_instance_id` (`process_instance_id`),
  KEY `idx_applicant_id` (`applicant_id`),
  KEY `idx_approver_id` (`approver_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Leave application';
```

**Status values:**

| Value | Description |
|------|------|
| `PENDING` | Pending approval |
| `APPROVED` | Approved (the process reached the archived end state) |
| `REJECTED` | Rejected |

#### Flowable Engine Tables

The `ACT_*` and `FLW_RU_BATCH*` tables are generated from the official Flowable 8.0.0 scripts, 32
tables in total, all created by `V1__baseline.sql`. Business code must not read or write these tables
directly; access them through the `WorkflowService` domain interface.

## Data Backup Module

### Backup Record Table (db_backup_record)

Stores the status, artifact location, checksum and per-table row-count snapshot for each backup.

```sql
CREATE TABLE `db_backup_record` (
  `id`               BIGINT        NOT NULL AUTO_INCREMENT COMMENT 'Backup record ID',
  `backup_no`        VARCHAR(64)   NOT NULL COMMENT 'Backup number',
  `trigger_type`     VARCHAR(20)   NOT NULL COMMENT 'Trigger type: SCHEDULED/MANUAL',
  `status`           VARCHAR(20)   NOT NULL COMMENT 'Status: RUNNING/SUCCESS/FAILED',
  `database_name`    VARCHAR(64)   NOT NULL COMMENT 'Source database name',
  `storage_type`     VARCHAR(20)   NULL COMMENT 'Storage type: local/silo/oss',
  `storage_path`     VARCHAR(512)  NULL COMMENT 'Encrypted backup object path',
  `ciphertext_size`  BIGINT        NULL COMMENT 'Ciphertext size (bytes)',
  `plaintext_size`   BIGINT        NULL COMMENT 'Plaintext size (bytes)',
  `checksum_sha256`  CHAR(64)      NULL COMMENT 'Plaintext SHA-256',
  `encryption`       VARCHAR(32)   NULL COMMENT 'Encryption algorithm',
  `dump_tool`        VARCHAR(64)   NULL COMMENT 'Export tool',
  `table_count`      INT           NULL COMMENT 'Table count',
  `table_stats_json` TEXT          NULL COMMENT 'Per-table row-count snapshot JSON',
  `started_at`       DATETIME      NOT NULL COMMENT 'Start time',
  `finished_at`      DATETIME      NULL COMMENT 'Finish time',
  `duration_ms`      BIGINT        NULL COMMENT 'Duration (milliseconds)',
  `error_message`    VARCHAR(1000) NULL COMMENT 'Sanitized error message',
  `created_by`       VARCHAR(64)   NULL COMMENT 'Triggered by',
  `create_time`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_time`      DATETIME      NULL ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_backup_no` (`backup_no`),
  KEY `idx_status_started` (`status`, `started_at`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database backup record';
```

### Restore Drill Record Table (db_restore_record)

Stores the target database, status, restored per-table row counts and difference details for each drill.

```sql
CREATE TABLE `db_restore_record` (
  `id`               BIGINT        NOT NULL AUTO_INCREMENT COMMENT 'Drill record ID',
  `backup_id`        BIGINT        NOT NULL COMMENT 'Backup record ID',
  `target_schema`    VARCHAR(64)   NOT NULL COMMENT 'Drill database name',
  `status`           VARCHAR(20)   NOT NULL COMMENT 'Status: RUNNING/SUCCESS/MISMATCH/FAILED',
  `table_count`      INT           NULL COMMENT 'Compared table count',
  `table_stats_json` TEXT          NULL COMMENT 'Per-table row counts after restore JSON',
  `mismatch_json`    TEXT          NULL COMMENT 'Row-count difference details JSON',
  `started_at`       DATETIME      NOT NULL COMMENT 'Start time',
  `finished_at`      DATETIME      NULL COMMENT 'Finish time',
  `duration_ms`      BIGINT        NULL COMMENT 'Duration (milliseconds)',
  `error_message`    VARCHAR(1000) NULL COMMENT 'Sanitized error message',
  `created_by`       VARCHAR(64)   NULL COMMENT 'Triggered by',
  `create_time`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Creation time',
  `update_time`      DATETIME      NULL ON UPDATE CURRENT_TIMESTAMP COMMENT 'Update time',
  PRIMARY KEY (`id`),
  KEY `idx_backup_id` (`backup_id`),
  KEY `idx_status_started` (`status`, `started_at`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Database restore drill record';
```

The drill database `iboot_restore_drill` is recreated by the application on demand; it is not a
business schema and is not managed by Flyway.

## Table Relationships

### 7.10 ER Diagram

```
┌─────────────┐       ┌─────────────────┐       ┌─────────────┐
│  sys_user   │       │  sys_user_role  │       │  sys_role   │
├─────────────┤       ├─────────────────┤       ├─────────────┤
│      id     │◄──────│    user_id      │       │      id     │
│   username  │       │    role_id      │──────►│  role_code  │
│   password  │       └─────────────────┘       │  role_name  │
│   dept_id   │                                 │  data_scope │
└──────┬──────┘                                 └──────┬──────┘
       │                                              │
       │                                              │
       │                                              ▼
       │                                      ┌─────────────────┐
       │                                      │  sys_role_menu  │
       │                                      ├─────────────────┤
       │                                      │    role_id      │
       │                                      │    menu_id      │
       │                                      └────────┬────────┘
       │                                               │
       │                                               ▼
       │                                       ┌─────────────┐
       └──────────────────────────────────────►│  sys_menu   │
                                               ├─────────────┤
                                               │      id     │
                                               │  parent_id  │
                                               │  menu_name  │
                                               │  permission │
                                               └─────────────┘

┌─────────────┐       ┌─────────────────┐       ┌─────────────┐
│  sys_user   │       │ sys_user_post   │       │  sys_post   │
├─────────────┤       ├─────────────────┤       ├─────────────┤
│      id     │◄──────│    user_id      │       │      id     │
│   dept_id   │       │    post_id      │──────►│  post_code  │
└──────┬──────┘       └─────────────────┘       │  post_name  │
       │                                         └─────────────┘
       │
       ▼
┌─────────────┐
│  sys_dept   │
├─────────────┤
│      id     │
│  parent_id  │
│  dept_code  │
│  dept_name  │
└─────────────┘
```

### 7.11 User-Role Relationship

- A user can have multiple roles
- A role can be held by multiple users
- The relationship is stored in `sys_user_role`

### 7.12 Role-Menu Relationship

- A role can access multiple menus
- A menu can be accessed by multiple roles
- The relationship is stored in `sys_role_menu`

### 7.13 User-Department Relationship

- A user belongs to one department
- A department can contain multiple users
- The relationship is stored in the `sys_user.dept_id` column

### 7.14 Department Hierarchy

- Departments support a multi-level tree structure
- Self-association is implemented through `sys_dept.parent_id`
- The root department has `parent_id` 0

## Index Design

### 7.15 Index Naming Conventions

| Index type | Naming prefix |
|----------|----------|
| Primary key index | PRIMARY KEY |
| Unique index | uk_ |
| Regular index | idx_ |

### 7.16 Index Design Principles

1. A primary key must exist and use an auto-increment ID
2. Foreign key columns must be indexed
3. Consider indexing frequently queried columns
4. Low-cardinality columns are not suitable for standalone indexes
5. Composite indexes follow the leftmost-prefix rule

### 7.17 Core Index List

| Table | Index name | Columns | Type | Description |
|------|--------|------|------|------|
| sys_user | PRIMARY | id | Primary key | Primary key index |
| sys_user | uk_username | username | Unique index | Unique username |
| sys_user | idx_dept_id | dept_id | Regular index | Department query |
| sys_user | idx_status | status | Regular index | Status filtering |
| sys_role | PRIMARY | id | Primary key | Primary key index |
| sys_role | uk_role_code | role_code | Unique index | Unique role code |
| sys_menu | PRIMARY | id | Primary key | Primary key index |
| sys_menu | idx_parent_id | parent_id | Regular index | Child menu query |
| sys_dept | PRIMARY | id | Primary key | Primary key index |
| sys_dept | idx_parent_id | parent_id | Regular index | Child department query |

## Data Dictionary

### 7.18 System Preset Dictionaries

#### User Gender (user_gender)

| Dictionary value | Dictionary label |
|--------|----------|
| 0 | Unknown |
| 1 | Male |
| 2 | Female |

#### User Status (user_status)

| Dictionary value | Dictionary label |
|--------|----------|
| 0 | Disabled |
| 1 | Normal |

#### Menu Type (menu_type)

| Dictionary value | Dictionary label |
|--------|----------|
| 1 | Directory |
| 2 | Menu |
| 3 | Button |

#### Data Scope (data_scope)

| Dictionary value | Dictionary label |
|--------|----------|
| 1 | All data scope |
| 2 | Custom data scope |
| 3 | Own department data scope |
| 4 | Own department and below data scope |
| 5 | Self-only data scope |

#### Yes/No (yes_no)

| Dictionary value | Dictionary label |
|--------|----------|
| 0 | No |
| 1 | Yes |

### 7.19 System Preset Configuration

| Configuration key | Configuration name | Default value |
|--------|----------|--------|
| sys.user.initPassword | Initial password | 123456 |
| sys.account.captchaEnabled | Captcha switch | true |
| sys.account.userPassword | Password policy | Must contain uppercase and lowercase letters, digits and special characters |
| sys.password.minLength | Minimum password length | 6 |
| sys.password.maxLength | Maximum password length | 20 |

### 7.20 System Preset Roles

| Role code | Role name | Description |
|----------|----------|------|
| ROLE_ADMIN | Super administrator | Built in; has all permissions |
| ROLE_USER | Regular user | Built in; has basic permissions |

### 7.21 System Preset Users

| Username | Password | Role | Description |
|--------|------|------|------|
| admin | admin123456 | ROLE_ADMIN | Super administrator |

## Knowledge-Base RAG Tables (ai_*)

Knowledge-base data lives in the `ai_*` tables of the shared `iboot` database; the schema is managed
by the `iboot-db-init` baseline.

| Table | Key columns / constraints | Purpose |
|---|---|---|
| `ai_knowledge_base` | `id`, `name`, `visibility(1-5)`, `owner_user_id`, `owner_dept_id`, `deleted`; `uk_kb_owner_name(owner_user_id, name, deleted)` | Knowledge-base metadata and visibility |
| `ai_kb_share_dept` | `kb_id`, `dept_id`; primary key `(kb_id, dept_id)` | Resolved shared departments (visibility 2/3/4) |
| `ai_document` | `id`, `kb_id`, `file_name`, `storage_key`, `content_hash`, `owner_user_id`, `owner_dept_id`, `status`, `attempts`, `next_attempt_at`, `deleted`; `uk_doc_hash(kb_id, content_hash, deleted)` | Document state machine and deduplication |
| `ai_document_chunk` | `id`, `doc_id`, `chunk_index`, `page_no`, `heading_path`, `content`, `token_count`; `uk_chunk(doc_id, chunk_index)` | Chunk source data for index rebuilds and citations |

Document status is `PENDING / PROCESSING / READY / FAILED`; workers claim work with
`FOR UPDATE SKIP LOCKED` and retry failures with backoff. Chunk content is also written to the
Elasticsearch index `iboot-kb-chunk-v1`, while MySQL keeps the source chunks for rebuilds and auditing.

## Wiki Knowledge Compilation Tables (ai_wiki*)

The V27 migration creates Wiki pages, append-only revisions, sources, links and document-level compile jobs; MySQL is the source of truth and ES holds only a rebuildable retrieval copy.

| Table | Key columns / constraints | Purpose |
|---|---|---|
| `ai_wiki_page` | `id`, `kb_id`, `slug`, `title`, `status(DRAFT/PUBLISHED/STALE)`, `latest_revision_no`, `published_revision_no`, `published_by`, `published_at`, `deleted`; `uk_wiki_page_slug(kb_id, slug, deleted)` | Page identity, state and publication pointer |
| `ai_wiki_page_revision` | `id`, `page_id`, `revision_no`, `title`, `summary`, `body`, `claims_json`, `links_json`, `model`, `prompt_version`, `prompt_tokens`, `completion_tokens`, `rollback_from_revision_id`, `created_by`; `uk_wiki_revision_no(page_id, revision_no)` | Append-only page revisions and rollback audit |
| `ai_wiki_page_source` | `page_id`, `doc_id`, `chunk_index`; primary key `(page_id, doc_id, chunk_index)`, `idx_wiki_source_doc(doc_id)` | Page source documents/chunks for incremental recompilation and permission intersection |
| `ai_wiki_link` | `id`, `from_page_id`, `target_slug`, `target_page_id`, `relation`; `uk_wiki_link(from_page_id, target_slug, relation)` | Bidirectional links within a knowledge base (outgoing resolution and backlinks) |
| `ai_wiki_compile_job` | `id`, `kb_id`, `doc_id`, `trigger_type`, `status`, `attempts`, `next_attempt_at`, `error_code`, `error_message`, `prompt_tokens`, `completion_tokens`; `idx_wiki_job_claim(status, next_attempt_at)` | Document-level compile job claiming, retries and usage |

Page states are `DRAFT / PUBLISHED / STALE`; only `PUBLISHED` pages and their current revision are written to the independent ES index `iboot-wiki-page-v1`, and pages move to `STALE` and leave retrieval when source documents change or are deleted.

## Agent, Skill and MCP Tables (ai_*)

Agent data also lives in the `ai_*` tables of the shared `iboot` database. Run records store only step
summaries, never the raw sensitive fields returned by tools.

| Table | Key columns / constraints | Purpose |
|---|---|---|
| `ai_agent` | `id`, `name`, `description`, `system_prompt`, `model`, `tool_allowlist_json`, `status`, `deleted`; `uk_agent_name(name, deleted)` | Agent definition and tool allow-list |
| `ai_agent_run` | `id`, `conversation_id`, `agent_id`, `user_id`, `status`, `pending_tool`, `pending_args_json`, `pending_args_digest`, `pending_expires_at`, `approval_granted_at`, `step_count`, `steps_json`, `skill_ids_json`, `input_tokens`, `output_tokens`, `error_code`, `finished_at`; `idx_run_user_time(user_id, create_time)`, `idx_run_pending(status, pending_expires_at)` | Run state machine, pending actions, skills used and audit trail |
| `ai_skill` | `id`, `content`, `name`, `description`, `visibility`, `owner_id`, `status`, `reviewer_id`, `reviewed_at`, `review_comment`, `publisher_id`, `published_at`, `suspended_by`, `suspended_at`, `deleted`; `idx_skill_available(visibility, status, deleted)`, `idx_skill_owner(owner_id, visibility, deleted)` | User skills, visibility, review/publish state and audit fields |
| `ai_mcp_server` | `id`, `name`, `url`, `transport`, `enabled`, `headers_json`, `auth_header_name`, `auth_env_var`, `auth_prefix`, `allowed_tools_json`, `read_only_tools_json`, `tools_json`, `tools_updated_at`, `last_check_at`, `last_error`, `request_timeout_seconds`, `deleted`; `uk_mcp_name(name, deleted)`, `idx_mcp_enabled(enabled, deleted)` | MCP server configuration, tool discovery snapshot and health state; only the auth environment variable name is stored |
| `ai_agent_graph_run` | `id`, `graph_name`, `user_id`, `status`, `current_node`, `nodes_json`, `outputs_json`, `pending_tool`, `pending_args_json`, `pending_args_digest`, `pending_expires_at`, `max_attempts`, `error_code`, `finished_at`; `idx_graph_run_user_time(user_id, create_time)`, `idx_graph_run_pending(status, pending_expires_at)` | Graph run checkpoint, node state and outputs, pending action; Agent sub-run IDs are kept in node state |

Run states are `RUNNING / PENDING_APPROVAL / EXECUTING / COMPLETED / REJECTED / EXPIRED / FAILED`.
The `pending_args_digest` of a pending action is compared at confirmation time, and after confirmation
the server executes with the original arguments.

Graph runs use the same states; an `EXECUTING` run older than `execution-timeout-seconds` fails with
`execution_timeout`. Graph runs are user-scoped, and `nodes_json` / `outputs_json` keep only node state,
digests and trimmed outputs.

## Related Documentation

### 7.22 Further Reading

- **[10 Backend Configuration](./10-backend-configuration.md)** - Database connection pool configuration and Flyway migration configuration
- **[12 Two-Level Cache Design](./12-two-level-cache.md)** - Cache architecture, including cache data consistency
