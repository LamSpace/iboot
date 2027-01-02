# 04 Feature Modules

> Language: [English](./04-feature-modules.md) · [中文](../zh/04-功能模块.md)

## Table of Contents

1. [System Management](#system-management)
2. [Organization Management](#organization-management)
3. [Message Push](#message-push)
4. [Business Search](#business-search)
5. [Approval Center](#approval-center)
6. [File Management](#file-management)
7. [Data Backup and Restore](#data-backup-and-restore)
8. [Monitoring and Operations](#monitoring-and-operations)
9. [Scheduled Job Management](#scheduled-job-management)
10. [Statistics and Analysis](#statistics-and-analysis)
11. [AI Workbench](#ai-workbench)

## System Management

### 4.1 Overview

The system management module provides the platform's foundational management capabilities, covering
users, roles, permissions, menus, dictionaries and configuration. It is the implementation foundation
of the RBAC (Role-Based Access Control) permission model.

### 4.2 Feature List

| Feature | Description | Navigation path |
|------|------|----------|
| User management | Create, read, update and delete system users; assign roles; manage status | System Management > User Management |
| Role management | Create, edit and delete roles; assign permissions | System Management > Role Management |
| Permission management | Define, assign and adjust permission points | System Management > Permission Management |
| Menu management | Configure, order and icon-set system menus | System Management > Menu Management |
| Data dictionary | Centrally manage system constants and enum values | System Management > Data Dictionary |
| Configuration management | Dynamically configure system parameters | System Management > Configuration Management |

### 4.3 User Management

**Feature details:**
- CRUD operations on user information
- User-role association management
- Configure the user's department
- User status management (enable/disable)
- View user login logs

**Data tables:**
- `sys_user` - user main table
- `sys_user_role` - user-role association table
- `sys_dept` - department table

**Backend implementation:**

| Layer | Class | Responsibility |
|------|------|------|
| Interfaces | `UserController` | Handles user-related HTTP requests |
| Application | `UserApplicationService` | Orchestrates user business processes |
| Domain | `User` | User entity with domain behavior |
| Domain | `UserRepository` | User repository interface |
| Infrastructure | `UserRepositoryImpl` | User repository implementation |
| Infrastructure | `UserMapper` | MyBatis Mapper interface |
| Infrastructure | `UserPO` | User persistence object |

**Typical flow:**
```
1. An administrator opens the user management page
2. Clicks "New user" and fills in username, password, nickname, email, phone and other information
3. Selects the department and assigns roles
4. After saving, the user can log in with the assigned account
5. User information or roles can be changed at any time afterwards
```

**DDD flow:**
```
Controller (interfaces layer)
    │
    ▼
UserApplicationService (application layer)
    │
    ├─► UserRepository (domain layer - query the user)
    ├─► PasswordService (domain layer - encrypt the password)
    ├─► User.create() (domain layer - create the entity)
    └─► UserRepository.save() (infrastructure layer - persist)
```

### 4.4 Role Management

**Feature details:**
- CRUD operations on roles
- Role permission configuration (menu permissions, data permissions)
- Role status management
- Statistics for users associated with a role

**Data scope ranges:**
| Scope | Description |
|------|------|
| All data scope | Can view all system data |
| Custom data scope | Can view data for specified departments |
| Own department data scope | Can view only own department data |
| Own department and below data scope | Can view own department and subordinate department data |
| Self-only data scope | Can view only own data |

**Data tables:**
- `sys_role` - role main table
- `sys_role_menu` - role-menu association table
- `sys_role_dept` - role-department association table

**Backend implementation:**

| Layer | Class | Responsibility |
|------|------|------|
| Interfaces | `RoleController` | Handles role-related HTTP requests |
| Application | `RoleApplicationService` | Orchestrates role business processes |
| Domain | `Role` | Role entity |
| Domain | `RoleRepository` | Role repository interface |
| Domain | `PermissionService` | Permission service handling permission logic |
| Infrastructure | `RoleRepositoryImpl` | Role repository implementation |
| Infrastructure | `RoleMapper` | MyBatis Mapper interface |

**Permission assignment flow:**
```
1. Select a role and open the permission assignment page
2. Check menu permissions (tree structure)
3. Select the data scope
4. After saving, RoleApplicationService calls:
   - RoleMapper.deleteRoleMenu() to delete old permissions
   - RoleMapper.insertRoleMenu() to insert new permissions
   - RoleMapper.updateRole() to update role information
```

### 4.5 Menu Management

**Feature details:**
- Tree-structure menu management
- Menu types (directory/menu/button)
- Menu path, component and icon configuration
- Menu permission identifiers
- Menu ordering

**Menu types:**
| Type | Description | Example |
|------|------|------|
| Directory | First- or second-level menu group | System Management |
| Menu | A concrete page route | User Management |
| Button | An action button inside a page | Create, edit, delete |

**Data tables:**
- `sys_menu` - menu table

**Backend implementation:**

| Layer | Class | Responsibility |
|------|------|------|
| Interfaces | `MenuController` | Handles menu-related HTTP requests |
| Application | `MenuApplicationService` | Orchestrates menu business processes |
| Domain | `Menu` | Menu entity |
| Domain | `MenuRepository` | Menu repository interface |
| Infrastructure | `MenuRepositoryImpl` | Menu repository implementation |
| Infrastructure | `MenuMapper` | MyBatis Mapper interface |

**Menu tree construction algorithm:**
```java
// Recursively build the tree structure
public List<MenuTreeNode> buildTree(List<Menu> menus, Long parentId) {
    return menus.stream()
        .filter(m -> Objects.equals(m.getParentId(), parentId))
        .map(menu -> {
            MenuTreeNode node = convertToTreeNode(menu);
            node.setChildren(buildTree(menus, menu.getId()));
            return node;
        })
        .toList();
}
```

### 4.6 Data Dictionary

**Feature details:**
- CRUD on dictionary types
- CRUD on dictionary data
- Caching and synchronization of dictionary values

**Typical dictionary types:**
| Dictionary type | Values | Description |
|----------|--------|------|
| user_gender | 0/1 | User gender |
| user_status | 0/1 | User status |
| role_status | 0/1 | Role status |
| yes_no | 0/1 | Yes/no selection |

**Data tables:**
- `sys_dict_type` - dictionary type table
- `sys_dict_data` - dictionary data table

**Backend implementation:**

| Layer | Class | Responsibility |
|------|------|------|
| Interfaces | `DictController` | Handles dictionary-related HTTP requests |
| Application | `DictApplicationService` | Orchestrates dictionary business processes |
| Domain | `DictType`, `DictData` | Dictionary entities |
| Domain | `DictRepository` | Dictionary repository interface |
| Infrastructure | `DictRepositoryImpl` | Dictionary repository implementation |

**Cache strategy:**
```java
@Cacheable(value = "dict", key = "#type")
public List<DictData> getDictDataByType(String type) {
    return dictRepository.findDataByType(type);
}

// Clear the cache after a dictionary update
@CacheEvict(value = "dict", key = "#data.dictType")
public void updateDictData(DictData data) {
    dictRepository.save(data);
}
```

### 4.6.1 Parameter Configuration

The parameter configuration page is under "System Management > Parameter Configuration" and maintains
runtime parameters in `sys_config`.

- **Group filter**: the filter bar provides a "Parameter Group" dropdown with six groups (Basics and Account Security, Announcements and Messages, File Storage, Monitoring and Alerts, Console Entries, Ungrouped) and the count for each; clearing means all, and selecting a group resets paging to the first page.
- **Filtering**: filter by configuration name, key and type; groups and filters can be combined.
- **Create/edit**: the form includes a "Parameter Group" dropdown; if none is selected, the value defaults to `other` (ungrouped); editing without a group does not overwrite the original group.
- **Export**: export Excel by the current group and filters, including "Group Code" and "Group" columns.
- **Group source**: group labels and ordering come from the `sys_config_group` dictionary; unmatched existing configurations are backfilled to `other` by a migration.

Related APIs: `GET /api/config/list` and `GET /api/config/export` take an optional `configGroup`
parameter; `GET /api/config/group-stats` returns the count per group. Groups affect queries and
presentation only and do not change configuration read caching.

## Organization Management

### 4.7 Overview

The organization management module manages the enterprise organization structure, supporting
departments, posts and a visual organization chart.

### 4.8 Feature List

| Feature | Description | Navigation path |
|------|------|----------|
| Department management | Create, read, update and delete departments; maintain parent-child relationships | Organization > Department Management |
| Post management | Set up and manage posts | Organization > Post Management |
| Organization chart | Visualize the organization structure | Organization > Organization Chart |

### 4.9 Department Management

**Feature details:**
- Department tree management
- Maintain department leader, contact phone, email and other information
- Department ordering
- Department status management

**Data tables:**
- `sys_dept` - department table

**Backend implementation:**

| Layer | Class | Responsibility |
|------|------|------|
| Interfaces | `DeptController` | Handles department-related HTTP requests |
| Application | `DeptApplicationService` | Orchestrates department business processes |
| Domain | `Dept` | Department entity |
| Domain | `DeptRepository` | Department repository interface |
| Infrastructure | `DeptRepositoryImpl` | Department repository implementation |
| Infrastructure | `DeptMapper` | MyBatis Mapper interface |

**Department tree query optimization:**
```java
// Cache the department tree in Redis
@Cacheable(value = "dept", key = "'tree'")
public List<DeptTreeNode> getDeptTree() {
    List<Dept> depts = deptMapper.selectAll();
    return buildDeptTree(depts, 0L);
}
```

### 4.10 Post Management

**Feature details:**
- CRUD operations on posts
- Post code, name and ordering
- Post status management

**Data tables:**
- `sys_post` - post table

**Backend implementation:**

| Layer | Class | Responsibility |
|------|------|------|
| Interfaces | `PostController` | Handles post-related HTTP requests |
| Application | `PostApplicationService` | Orchestrates post business processes |
| Domain | `Post` | Post entity |
| Domain | `PostRepository` | Post repository interface |
| Infrastructure | `PostRepositoryImpl` | Post repository implementation |

### 4.11 Organization Chart

**Feature details:**
- Tree visualization of the organization structure
- Expand/collapse nodes
- Show department leaders and contact information
- Export as an image

**Backend implementation:**
```java
// Get organization chart data
@GetMapping("/org-chart")
public Result<List<OrgChartNode>> getOrgChart() {
    return Result.success(deptService.getOrgChart());
}

// OrgChartNode response object
public record OrgChartNode(
    Long id,
    String name,
    String leader,
    String phone,
    List<OrgChartNode> children
) {}
```

## Message Push

### 4.12 Overview

The message push module uses SSE (Server-Sent Events) to push real-time messages from the server to
clients, supporting in-app notifications, read-status synchronization and system notifications.

> **Deployment ownership (phase 2)**: the module has moved to the independent `iboot-notify` service
> (8084), including the message center, announcements, message templates, notification delivery, SSE
> push and content search; the legacy admin-side implementation was deleted with
> `remove-notify-from-admin`, leaving only cross-service contracts such as `NotificationPort`.
> See [23 Microservice Foundation Guide §11.7](./23-microservice-foundation-guide.md).

### 4.13 Feature List

| Feature | Description | Navigation path |
|------|------|----------|
| In-app messages | Send and receive private messages between users | Message Center > My Messages |
| Message read | Synchronize message read status | Message Center > My Messages |
| System notifications | Push system announcements and notifications | Message Center > System Notifications |
| Real-time push | SSE-based real-time message push | - |
| Online status | Detect user online status | - |

### 4.14 Technical Architecture

| Component | Description |
|------|------|
| SSE | Server-Sent Events, a server push protocol |
| Spring SseEmitter | Spring Framework SSE support |
| Redis Pub/Sub | Message broadcast in cluster mode |
| CloudEvents | Event format specification |

**Push modes:**
| Mode | Description | Use case |
|------|------|----------|
| Unicast | Send to a single user | Private message notifications |
| Multicast | Send to multiple users | Group notifications |
| Broadcast | Send to all online users | System announcements |

### 4.15 Backend Implementation

| Layer | Class | Responsibility |
|------|------|------|
| Endpoint | `PushEndpoint` | SSE connection entry, handles `/api/push/connect` |
| Service | `PushEventService` | Push event service supporting unicast/multicast/broadcast |
| Manager | `SseEmitterManager` | SSE connection manager maintaining the connection pool |
| Listener | `MessagePushListener` | Listens to business events and triggers pushes |
| Broadcaster | `RedisPushEventBroadcaster` | Redis cluster event broadcast |
| Configuration | `PushProperties` | Push configuration properties |
| Event | `PushEvent` | Push event data model (CloudEvents-compatible) |

**Message push flow:**
```
1. User A sends a message to user B
   ↓
2. MessageApplicationService saves the message
   ↓
3. Publishes a MessageSentEvent
   ↓
4. MessagePushListener receives the event (@TransactionalEventListener)
   ↓
5. PushEventService builds a PushEvent
   ↓
6. SseEmitterManager sends an SSE message to user B
   ↓
7. User B's browser receives and displays the notification
```

**Configuration example:**
```yaml
iboot:
  push:
    # Broadcaster type: LOCAL (single node) or REDIS (cluster)
    broadcaster: local
    # SSE configuration
    sse:
      # Connection timeout (milliseconds)
      timeout: 300000
      # Heartbeat interval (milliseconds)
      heartbeat-interval: 30000
    # Redis configuration (used in cluster mode)
    redis:
      channel: iboot:push:events
```

### 4.16 Frontend Implementation

| File | Description |
|------|------|
| `utils/eventsource.ts` | SSE client wrapper with automatic reconnection |
| `stores/push.ts` | Push store managing connection state and messages |
| `composables/usePush.ts` | Push composable |
| `NotificationBell.vue` | Notification bell component |
| `NotificationList.vue` | Notification list component |

**Frontend connection example:**
```typescript
// SSE client connection (the token is passed as a URL parameter)
const token = useUserStore().token
const url = `${BASE_URL}/api/push/connect?t=${token}`
const eventSource = new EventSource(url)

// Listen for new messages
eventSource.addEventListener('message.new', (event) => {
  const data = JSON.parse(event.data)
  // Update the notification bell badge
  // Show a message prompt
})
```

### 4.17 Push Event Types

| Event type | Source | Description |
|---------|---------|------|
| `message.new` | `/message` | New message push |
| `message.read` | `/message` | Message read notification |
| `system.notify` | `/system` | System notification |
| `heartbeat` | `/system` | Heartbeat |

### 4.18 Cluster Support

In multi-instance deployments, Redis Pub/Sub provides cross-instance message push. For the detailed
architecture, see [15 SSE Push Integration](./15-sse-push.md).

### 4.19 Monitoring Metrics

| Metric name | Type | Description |
|---------|------|------|
| `push_connection_active` | Gauge | Current online connections |
| `push_event_sent_total` | Counter | Cumulative successful pushes |
| `push_event_failed_total` | Counter | Cumulative failed pushes |

### 4.20 Security Mechanisms

- **Authentication**: the JWT Token is passed as a URL parameter (`?t=xxx`)
- **Allow-list**: `/api/push/**` is not on the security allow-list and requires authentication
- **Heartbeat keepalive**: a 30-second heartbeat keeps the connection active
- **Reconnection**: the client reconnects automatically (every 3 seconds)

## Business Search

### Overview

Unified full-text search based on Elasticsearch 9, covering published announcements and in-app
messages received by the current user.

### Feature List

| Feature | Description |
|------|------|
| Keyword search | Chinese full-text matching on title and body (`cjk` analyzer) with highlighted fragments |
| Type filter | `notice` / `message`; all types by default |
| Visibility isolation | Announcements are visible to all logged-in users; messages are visible only to the actual recipient and cannot be searched after the inbox entry is deleted |
| Scheduled reconciliation | Replays changes from the last 10 minutes every 5 minutes, filling gaps after lost events or downtime |

### Implementation Notes

- Index `iboot-content-v1`, isolated from the runtime log index `iboot-logs-*`.
- Writes run asynchronously after the business transaction commits; index failures do not affect
  the business and are covered by reconciliation.
- A full backfill runs once at startup; the application still starts when Elasticsearch is unavailable,
  and search degrades to empty results.
- File content search is out of scope here and is implemented with the phase-1 RAG parsing pipeline.

## Approval Center

### Overview

A leave approval center based on Flowable 8. An applicant chooses an approver and submits a leave
request; the approver handles the task and gives an approve or reject decision; participants and
administrators can view application details and the full approval history.

### Feature List

| Feature | Description |
|------|------|
| Submit leave | Choose an approver and fill in the type, start/end time and reason; self-approval is forbidden |
| My tasks | List only tasks assigned to the current user and not yet handled |
| My handled | List tasks handled by the current user and their decisions |
| My applications | Page through self-submitted applications with status filtering |
| Approval action | Approve (comment optional) or reject (reason required); repeated handling returns a conflict |
| Details and history | Show application fields, current status and the submit/approval timeline |

### Implementation Notes

- The workflow engine is abstracted by `domain/workflow/WorkflowService` and implemented by `infrastructure/workflow/FlowableWorkflowAdapter`; the business layer does not depend on Flowable types.
- `ACT_*` and `FLW_RU_BATCH*` tables are created by `V1__baseline.sql` in `iboot-db-init`; the engine does not create tables automatically, and IDM, the async executor and the event registry are disabled.
- The business table `biz_leave_application` maps one-to-one to the process instance, with a unique `process_instance_id`.
- Business status and process progress are updated in the same transaction and roll back together if any step fails.
- Visibility: applicants see their own, approvers see tasks assigned to them; users with `approval:list` or `approval:query` can view all.

## File Management

### 4.20 Overview

The file management module provides full lifecycle management: upload, storage, preview and download.

### 4.21 Feature List

| Feature | Description | Navigation path |
|------|------|----------|
| File upload | Single/multiple file upload | File Management > File List |
| File list | Classified view and management of files | File Management > File List |
| File preview | Preview file content online | File Management > File List |
| File download | Download files | File Management > File List |
| File deletion | Delete files (batch supported) | File Management > File List |
| File classification | File classification and tag management | File Management > File Classification |
| Import/export | Data import and export | File Management > Import/Export |

### 4.22 File Storage

The system uses Silo object storage by default (`sys.file.storageType=silo` after the V8 migration);
local storage remains as a development and fallback option. For switching and the full environment
variable list, see [10 Backend Configuration §10.18](./10-backend-configuration.md#1018-silo-object-storage-configuration).

| Storage | Description | Use case |
|----------|------|----------|
| Silo object storage | Distributed object storage, the default implementation | Production, full Docker deployment |
| Local storage | Files stored on the server's local disk | Local development, fallback without object storage |
| Cloud storage | Alibaba Cloud OSS | Cloud deployment |

**Backend implementation - storage strategies:**

| Class | Responsibility |
|------|------|
| `FileStorageStrategy` | Storage SPI: save, read, delete, URL generation |
| `LocalFileStorageStrategy` | Local filesystem implementation |
| `SiloFileStorageStrategy` | Silo object storage implementation |
| `OssFileStorageStrategy` | Alibaba Cloud OSS object storage implementation |
| `FileStorageConfig` | Selects the storage implementation by `sys.file.storageType` (overridable by `IBOOT_FILE_STORAGE_TYPE`) |
| `SiloProperties` | Silo configuration properties, overridable by `IBOOT_FILE_SILO_*` environment variables |
| `OssProperties` | OSS configuration properties (keys read from environment variables) |
| `FileController` | File upload/download APIs |
| `FileApplicationService` | File business logic |

**OSS configuration (effective when `sys.file.storageType=oss`):**

| Configuration | Source | Description |
|--------|------|------|
| `sys.file.oss.endpoint` | `sys_config` | Fill in per region, for example `https://oss-cn-hangzhou.aliyuncs.com` |
| `sys.file.oss.bucketName` | `sys_config` | The bucket must exist in advance; the application does not create it |
| `sys.file.oss.urlExpireSeconds` | `sys_config` | Presigned URL validity, 3600 seconds by default |
| `IBOOT_OSS_ACCESS_KEY_ID` | Environment variable | AccessKeyId, never stored in the database or repository |
| `IBOOT_OSS_ACCESS_KEY_SECRET` | Environment variable | AccessKeySecret, never stored in the database or repository |

Minimum RAM policy recommendation: scope `oss:PutObject`, `oss:GetObject`, `oss:DeleteObject` and
`oss:ListObjects` to the target bucket and prefix.
| `FileMapper` / `FilePO` | File metadata persistence |

**File upload flow:**
```java
@PostMapping("/upload")
public Result<FileInfo> uploadFile(@RequestParam("file") MultipartFile file) {
    // 1. Validate the file type and size
    fileService.validateFile(file);

    // 2. Generate the file name
    String fileName = FileUtil.generateFileName(file.getOriginalFilename());

    // 3. Upload to Silo
    siloService.putObject(bucketName, fileName, file.getInputStream());

    // 4. Save file metadata to the database
    FileInfo fileInfo = fileService.saveFileInfo(file, fileName);

    return Result.success(fileInfo);
}
```

**Silo configuration:**
```yaml
silo:
  endpoint: https://localhost:9000
  access-key: ${IBOOT_FILE_SILO_ACCESS_KEY}
  secret-key: ${IBOOT_FILE_SILO_SECRET_KEY}
  bucket-name: iboot-files
  read-timeout: 30
  write-timeout: 30
```

### 4.23 Supported File Types

| Type | Extensions | Preview support |
|------|--------|----------|
| Images | jpg, png, gif, svg | Supported |
| Documents | pdf, doc, docx, xls, xlsx | Supported |
| Text | txt, md, json, xml | Supported |
| Archives | zip, rar, tar, gz | Not supported |

## Data Backup and Restore

### 4.24 Overview

The data backup and restore module provides full logical database backups, encrypted storage and
verifiable restore drills. Quartz triggers backups on a schedule, and administrators can also trigger
one manually; restores write only to an isolated drill database and never touch the business database.

### 4.25 Feature List

| Feature | Description | Navigation path |
|------|------|----------|
| Back up now | Manually trigger a full logical backup | System Operations > Data Backup |
| Backup records | View status, trigger method, size, storage, checksum and duration | System Operations > Data Backup |
| Restore drill | Restore a successful backup into an isolated database and compare row counts per table | System Operations > Data Backup > Restore Drill |
| Drill records | View target database, status, duration and the list of differing tables | System Operations > Data Backup > Drill Records |
| Scheduled backup | Triggered by Quartz every day at 02:00 | System Operations > Scheduled Jobs |

### 4.26 Implementation Notes

**Execution chain:**

```text
Quartz / manual trigger
  -> record RUNNING
  -> mysqldump (docker exec reuses the 8.4 client in the container)
  -> plaintext SHA-256
  -> AES-256-GCM encryption
  -> temporary file
  -> FileStorageStrategy (Silo / local / OSS)
  -> record SUCCESS
```

- Export uses `--single-transaction --quick --default-character-set=utf8mb4 --set-gtid-purged=OFF --no-tablespaces` and writes no database name, so it can be restored into a drill database.
- The database password is passed only through the `MYSQL_PWD` process environment, never on the command line.
- The backup object path is `backup/{database}/{yyyy}/{MM}/{dd}/{backupNo}.sql.enc`.
- Restore drills always target `iboot_restore_drill`: drop and recreate, restore, then compare row counts per table; any target pointing at the business database is rejected.
- Corrupted ciphertext or a checksum mismatch fails before any DDL.

**Key classes:**

| Layer | Class | Responsibility |
|---|---|---|
> Since phase 2, these implementations live in the independent `iboot-job` service (port 8085); the admin side no longer owns them.

| Layer | Class | Responsibility |
|---|---|---|
| interfaces | `BackupController` | Backup/drill management APIs |
| application | `BackupApplicationService` | Backup orchestration, concurrency gate, state machine |
| application | `RestoreDrillService` | Decryption validation, drill database rebuild, row-count comparison |
| domain | `BackupExecutor` | Export/restore/create-database/row-count SPI |
| infrastructure | `BackupCipher` | AES-256-GCM streaming encryption/decryption |
| infrastructure | `MysqldumpBackupExecutor` | mysqldump/mysql and JDBC implementation |
| infrastructure | `BackupTask` | Quartz task entry `backupTask.run` |

> Operating steps, configuration and troubleshooting are in [21 Data Backup and Restore Guide](./21-backup-restore-guide.md).

## Monitoring and Operations

### 4.27 Overview

The monitoring and operations module provides real-time monitoring and alerting for system health.

### 4.28 Feature List

| Feature | Description | Navigation path |
|------|------|----------|
| Online user monitoring | Real-time online user statistics and details | Monitoring > Online Users |
| Service monitoring | Service health checks | Monitoring > Service Monitoring |
| Redis monitoring | Redis cache status monitoring | Monitoring > Redis Monitoring |
| SQL monitoring | SQL execution analysis and slow queries | Monitoring > SQL Monitoring |
| Performance monitoring | CPU, memory and disk monitoring | Monitoring > Performance Monitoring |
| Alert management | Alert rules and notification configuration | Monitoring > Alert Management |

### 4.29 Monitoring Metrics

| Metric category | Item | Alert threshold |
|----------|--------|----------|
| System resources | CPU usage | > 80% |
| System resources | Memory usage | > 85% |
| System resources | Disk usage | > 90% |
| Application performance | API response time | > 2s |
| Application performance | Error rate | > 1% |
| Database | Connection pool usage | > 80% |
| Database | Slow query count | > 10/min |
| Cache | Cache hit rate | < 60% |

**Backend monitoring implementation:**

| Component | Description |
|------|------|
| Spring Boot Actuator | Provides health and metrics endpoints |
| Micrometer | Metrics collection facade supporting multiple monitoring systems |
| Prometheus | Time-series database for collecting and storing metrics |
| Grafana | Visualization dashboards |
| Druid Monitor | Database connection pool monitoring |
| Redis Monitor | Redis status monitoring |

**Monitoring configuration:**
```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
  endpoint:
    health:
      show-details: always
  metrics:
    export:
      prometheus:
        enabled: true
    tags:
      application: iboot-system
```

**Custom business metrics:**
```java
@Component
public class BusinessMetrics {

    private final MeterRegistry meterRegistry;

    // Record successful logins
    public void recordLoginSuccess() {
        meterRegistry.counter("user.login.success").increment();
    }

    // Record failed logins
    public void recordLoginFailed() {
        meterRegistry.counter("user.login.failed").increment();
    }

    // Update the online user count
    public void updateOnlineUsers(int count) {
        meterRegistry.gauge("user.online.count", count);
    }
}
```

## Scheduled Job Management

### 4.30 Overview

The scheduled job management module schedules, executes and monitors periodic jobs.

### 4.31 Feature List

| Feature | Description | Navigation path |
|------|------|----------|
| Job list | View and manage scheduled jobs | Scheduled Jobs > Job List |
| Create job | Create a new scheduled job | Scheduled Jobs > Job List |
| Edit job | Modify job configuration | Scheduled Jobs > Job List |
| Enable/disable | Enable or disable a job | Scheduled Jobs > Job List |
| Execution log | View job execution records | Scheduled Jobs > Execution Log |

### 4.32 Cron Expression Examples

| Cron expression | Meaning |
|-------------|------|
| 0 0 * * * ? | Every hour |
| 0 0 2 * * ? | Every day at 2 AM |
| 0 0 3 ? * SUN | Every Sunday at 3 AM |
| 0 0 1 1 * ? | Every January 1 at 1 AM |
| 0/30 * * * * ? | Every 30 seconds |

**Backend implementation - Quartz configuration (owned by `iboot-job` since phase 2, cluster mode):**
```yaml
spring:
  quartz:
    job-store-type: jdbc
    jdbc:
      initialize-schema: never
    scheduler-name: iBootScheduler
    overwrite-existing-jobs: true
    properties:
      org.quartz.jobStore.tablePrefix: QRTZ_
      org.quartz.jobStore.isClustered: true
      org.quartz.scheduler.instanceId: AUTO
      org.quartz.threadPool.threadCount: 10
```

**Scheduled job implementation:**
```java
// Job entity
@Data
@TableName("sys_job")
public class Job {
    private Long id;
    private String jobName;
    private String jobGroup;
    private String invokeTarget;  // Invocation target
    private String cronExpression;
    private String misfirePolicy;
    private Integer concurrent;
    private Integer status;
}

// Job execution
@Component
public class JobExecution {

    @Autowired
    private Scheduler scheduler;

    // Add a scheduled job
    public void addJob(Job job) {
        JobDetail jobDetail = JobBuilder.newJob(QuartzJobExecution.class)
            .withIdentity(job.getJobName(), job.getJobGroup())
            .build();

        CronTrigger trigger = TriggerBuilder.newTrigger()
            .withIdentity(job.getJobName(), job.getJobGroup())
            .withSchedule(CronScheduleBuilder.cronSchedule(job.getCronExpression()))
            .build();

        scheduler.scheduleJob(jobDetail, trigger);
    }
}
```

## Statistics and Analysis

### 4.33 Overview

The statistics and analysis module provides data statistics, visual charts and report export to
support business decisions.

### 4.34 Feature List

| Feature | Description | Navigation path |
|------|------|----------|
| Data statistics reports | Statistical reports for various business data | Statistics > Data Reports |
| System usage analysis | Analysis of system usage | Statistics > Usage Analysis |
| Dashboard | Visual data dashboard | Statistics > Dashboard |
| Report export | Export report data as Excel/PDF | Statistics > Data Reports |

### 4.35 Statistical Dimensions

| Dimension | Metrics |
|------|------|
| User statistics | Total users, new users, active users |
| Access statistics | PV, UV, average visit duration |
| Business statistics | Business volume, success rate, average duration |
| System statistics | System availability, error rate, alert count |

### 4.36 Visual Charts

| Chart type | Use case |
|----------|----------|
| Line chart | Trend analysis |
| Bar chart | Comparison analysis |
| Pie chart | Proportion analysis |
| Area chart | Cumulative trends |
| Radar chart | Multi-dimensional comparison |
| Gauge chart | Goal completion |

**Backend statistics APIs:**
```java
@RestController
@RequestMapping("/api/statistics")
public class StatisticsController {

    @Autowired
    private StatisticsService statisticsService;

    // Get dashboard statistics
    @GetMapping("/dashboard")
    public Result<DashboardStats> getDashboardStats() {
        return Result.success(statisticsService.getDashboardStats());
    }

    // Get user trend data
    @GetMapping("/user-trend")
    public Result<List<TrendData>> getUserTrend(
        @RequestParam String startDate,
        @RequestParam String endDate) {
        return Result.success(statisticsService.getUserTrend(startDate, endDate));
    }

    // Export an Excel report
    @GetMapping("/export")
    public void exportToExcel(HttpServletResponse response) throws IOException {
        statisticsService.exportToExcel(response);
    }
}
```

**Excel export implementation (FastExcel):**
```java
@Service
public class ExcelExportService {

    public void exportToExcel(HttpServletResponse response) throws IOException {
        response.setContentType("application/vnd.ms-excel");
        response.setCharacterEncoding("utf-8");
        String fileName = URLEncoder.encode("User Data Report", "UTF-8");
        response.setHeader("Content-Disposition",
            "attachment;filename=" + fileName + ".xlsx");

        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("User Data");

            // Create the header row
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Username");
            header.createCell(1).setCellValue("Nickname");
            header.createCell(2).setCellValue("Email");

            // Fill in the data
            List<User> users = userMapper.selectAll();
            int rowNum = 1;
            for (User user : users) {
                Row row = sheet.createRow(rowNum++);
                row.createCell(0).setCellValue(user.getUsername());
                row.createCell(1).setCellValue(user.getNickname());
                row.createCell(2).setCellValue(user.getEmail());
            }

            workbook.write(response.getOutputStream());
        }
    }
}
```

## AI Workbench

### Overview

The AI workbench is hosted by the independent `iboot-ai` service and provides multi-turn streaming
chat for logged-in users. It shares Redis sessions, and resource servers verify signatures with the
JWK public key from `iboot-auth`; sessions are isolated per user, token usage is metered daily and
blocked by quota.

### Feature List

| Feature | Description |
|------|------|
| Smart chat | Multi-turn context, SSE streaming output, deep thinking disabled by default |
| Session management | Session list, history messages, per-user isolation |
| Knowledge-base RAG | PDF/DOCX/TXT/MD upload, parsing, chunking, Embedding, BM25 + kNN + application-layer RRF, citation tracing |
| LLM Wiki knowledge compilation | Document-level asynchronous compilation, reviewable/rollback pages, bidirectional links and claim provenance, source-document permission intersection and extra recall source |
| RAG permission consistency | RBAC + five-level data scope before retrieval; low-privilege users must not recall unauthorized content |
| Document parsing | Text PDF/DOCX; scanned OCR (`qwen3.5-ocr`) is pluggable and disabled by default |
| Agent orchestration | Governed tool allow-list, two-phase write confirmation, run audit and deterministic replay |
| Knowledge graph | Organization and RBAC graph, multi-hop queries and name resolution |
| Skill library | Built-in and user skills, two-stage review/publish, four-eyes principle and run-time prompt snapshots |
| MCP client | External MCP server registry, dynamic tool discovery, default-write confirmation and fault isolation |
| Usage panel | Tokens used today and remaining quota |
| Cost control | Global 2000 ten-thousand/day, 20 ten-thousand/day per user; Embedding / OCR daily quotas |
| Observability | Token, first-token latency, error rate, RAG request/empty-result/OCR-page metrics and alerts |

### Implementation Notes

- **Independent service**: `iboot-ai`, port 8081, not inside the iboot-system process;
- **Authentication**: verify the auth service JWK public key and read Redis `login_tokens:<jti>`; knowledge-base retrieval additionally calls iboot-system `GET /api/auth/scope` for the five-level data scope;
- **Streaming**: POST + SSE; normal chat is `meta → token → done`, RAG is `meta → citations → token → done`, and `error` is sent on failure;
- **Memory**: Spring AI `MessageWindowChatMemory` + a custom Redis repository; retrieval context is not written to memory;
- **Knowledge-base storage**: `ai_*` tables in the shared MySQL `iboot` database, ES index `iboot-kb-chunk-v1`, Silo bucket `iboot-ai`;
- **LLM Wiki**: MySQL stores `ai_wiki_page*`, `ai_wiki_link` and `ai_wiki_compile_job`; ES uses the independent index `iboot-wiki-page-v1`; page visibility is the intersection of all source documents' permissions, only published pages participate in Q&A, and document changes trigger incremental recompilation of source pages;
- **Retrieval**: BM25 + kNN are queried separately with the same permission filter, fused in the application layer by `1/(60+rank)` (the ES basic license has no native RRF);
- **Skill library**: built-in skills ship on the classpath and user skills live in `ai_skill`; at run time only
  the skill body is appended to the system prompt, without registering tools or executing code, and the tool
  allow-list and write confirmation stay unchanged;
- **MCP client**: connects only to administrator-registered HTTP(S) servers, discovers tools and registers
  them as `mcp__<server>__<tool>`; a server's read-only claim is ignored, tools default to write confirmation,
  and a failed server never affects local tools or ordinary chat;
- **Models**: Bailian `qwen3.8-flash` and `text-embedding-v4`; `base-url` must include `/v1`.

Detailed configuration, APIs and troubleshooting are in [22 AI Workbench Guide](./22-ai-workbench-guide.md).

## Service Governance

| Capability | Implementation |
|------|------|
| Gateway route rate limiting | QPS configured by route ID (`workflow`, `notify`); over-limit returns a unified JSON `429` |
| Cross-service circuit breaking and degradation | `iboot-workflow → iboot-notify` notification registration; circuit breaking on the exception ratio, failures do not block approval |
| Entry flow control | `/internal/notifications` in `iboot-notify` is rate-limited by URL |
| Rules and observability | Nacos `SENTINEL_GROUP` is the authoritative source; observe in Sentinel Dashboard; `sentinel_*` metrics flow into Prometheus |
| Console entries | The portal's "Microservice Governance" provides Nacos, Sentinel and other entries; Druid is selected per module, Swagger aggregates the seven business modules; entry cards open in a new tab, showing credentials during development and only accounts and sources in production |

Rule maintenance, Dashboard access boundaries and failure drills are in
[23 Microservice Foundation Guide §13](./23-microservice-foundation-guide.md).

## Related Documentation

### 4.101 Further Reading

- **[11 Observability](./11-observability.md)** - Detailed design of the monitoring module, including the Prometheus + Grafana monitoring solution
- **[12 Two-Level Cache Design](./12-two-level-cache.md)** - Cache architecture details, including dictionary cache and department cache scenarios
- **[15 SSE Push Integration](./15-sse-push.md)** - SSE message push details, including architecture, frontend/backend implementation, cluster support and metrics
