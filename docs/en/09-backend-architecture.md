# 09 Backend Architecture

> Language: [English](./09-backend-architecture.md) · [中文](../zh/09-后端技术架构详解.md)

## Table of Contents

1. [Backend Overview](#backend-overview)
2. [Technology Stack](#technology-stack)
3. [MapStruct Object Mapping](#910-mapstruct-object-mapping)
4. [DDD Layered Architecture](#ddd-layered-architecture)
5. [Core Module Design](#core-module-design)
6. [Security Architecture](#security-architecture)
7. [Cache Architecture](#cache-architecture)
8. [SSE Push Architecture](#sse-push-architecture)
9. [Database Design](#database-design)
10. [API Design Conventions](#api-design-conventions)
11. [Logging and Monitoring](#logging-and-monitoring)
12. [Scheduled Jobs](#scheduled-jobs)
13. [File Storage](#file-storage)
14. [Search Engine](#search-engine)
15. [Related Documentation](#related-documentation)

## Backend Overview

### 9.1 Project Information

| Item | Value |
|------|-----|
| Project name | iBoot |
| GroupId | com.iboot |
| ArtifactId | iboot-system |
| Modules | Eight business services, gateway, `iboot-ops` operations console, and shared libraries such as `iboot-kernel` / `iboot-service-authz`; see [03 Architecture](./03-architecture.md) and [23 Microservice Foundation Guide §8.1](./23-microservice-foundation-guide.md) |
| Version | 1.0.0 |
| Java version | 25 |
| Spring Boot version | 4.0.3 |
| Encoding | UTF-8 |

> The repository is multi-module: eight business services, the gateway, the `iboot-ops` operations
> console, the `iboot-kernel` shared kernel, the `iboot-service-authz` service-to-service authorization
> library, and the `iboot-cli` command-line tool. Business services share Redis sessions, and resource
> servers verify signatures with the `iboot-auth` JWK public key; processes, ports and dependencies are
> independent. `iboot-ops` does not depend on the kernel and does not participate in business
> authentication. Service ports are in [23 Microservice Foundation Guide §8.1](./23-microservice-foundation-guide.md).
>
> The Lombok annotations in the code examples only omit boilerplate. The project does not use Lombok; real code uses explicit constructors and accessors.

### 9.2 Design Principles

1. **DDD (Domain-Driven Design)**: encapsulate business logic in the domain model and keep business separate from technology
2. **Layered architecture**: interfaces, application, domain and infrastructure layers with clear responsibilities
3. **RESTful API**: follow REST conventions and provide uniform HTTP interfaces
4. **Security first**: multi-layer protection including authentication, authorization and auditing
5. **Observability**: a complete logging, metrics and tracing system

## Technology Stack

### 9.3 Core Framework Dependencies

| Dependency | Version | Purpose |
|------|------|------|
| spring-boot-starter-web | 4.0.3 | Web application development |
| spring-boot-starter-security | 4.0.3 | Security and authentication |
| spring-boot-starter-validation | 4.0.3 | Parameter validation |
| spring-boot-starter-aop | 4.0.3 | Aspect-oriented programming |
| spring-boot-starter-actuator | 4.0.3 | Application monitoring |
| spring-boot-starter-quartz | 4.0.3 | Scheduled job scheduling |
| spring-boot-starter-data-redis | 4.0.3 | Redis client |

> `iboot-ai` additionally depends on Spring AI 2.0.1 (`spring-ai-starter-model-openai`), Micrometer,
> Spring JDBC/Flyway, Elasticsearch 9.2.5, Silo, PDFBox and Apache POI for chat, Embedding,
> knowledge-base ingestion/retrieval, OCR and AI metrics; the main application does not include these
> dependencies. The knowledge base uses the `ai_*` tables in the shared `iboot` database.

### 9.4 Data Access Dependencies

| Dependency | Version | Purpose |
|------|------|------|
| mybatis-spring-boot-starter | 4.0.1 | MyBatis ORM framework |
| pagehelper-spring-boot-starter | 2.1.1 | Pagination plugin |
| mysql-connector-j | 9.1.0 | MySQL driver |
| druid-spring-boot-4-starter | 1.2.28 | Database connection pool |
| flyway-core | 11.14.1 | Database version management |
| flyway-mysql | 11.14.1 | Flyway MySQL support |

### 9.5 Security and Authentication Dependencies

| Dependency | Version | Purpose |
|------|------|------|
| jjwt-api | 0.13.0 | JWT generation and parsing |
| jjwt-impl | 0.13.0 | JWT implementation |
| jjwt-jackson | 0.13.0 | JWT JSON handling |

### 9.6 Utility Dependencies

| Dependency | Version | Purpose |
|------|------|------|
| mapstruct | 1.6.3 | Object mapping framework |
| commons-lang3 | 3.14.0 | Apache general utilities |
| commons-io | 2.20.0 | IO utilities |
| commons-collections4 | 4.4 | Collection utilities |
| commons-codec | 1.16.1 | Encoding/decoding utilities |
| guava | 33.4.0-jre | Google core libraries |
| caffeine | 3.1.8 | Local cache |

### 9.7 Documentation and Monitoring Dependencies

| Dependency | Version | Purpose |
|------|------|------|
| springdoc-openapi-starter-webmvc-ui | 3.0.2 | OpenAPI 3 documentation |
| micrometer-core | - | Metrics library |
| micrometer-registry-prometheus | - | Prometheus metrics export |
| spring-boot-admin-starter-server | 4.0.2 | Server for the `iboot-ops` operations console; instances are discovered through Nacos, without client push |

### 9.8 Object Storage and Search Dependencies

| Dependency | Version | Purpose |
|------|------|------|
| minio | 8.5.7 | MinIO object storage client |
| elasticsearch-java | 9.2.5 | Elasticsearch client (managed by Boot 4.0.3) |
| logstash-logback-encoder | 9.0 | Logstash log encoder |

### 9.9 Data Processing Dependencies

| Dependency | Version | Purpose |
|------|------|------|
| fastexcel | 0.19.0 | Excel export |
| oshi-core | 6.6.5 | System information collection |
| commons-compress | 1.27.1 | File compression |

### 9.10 MapStruct Object Mapping

MapStruct is a high-performance object mapping framework that generates type-safe mapping code at
compile time.

**Core features:**
- **Compile-time code generation**: no runtime overhead, excellent performance
- **Type safety**: mapping configuration is checked at compile time
- **Zero dependencies**: generated code does not depend on the MapStruct runtime

**Mapper interface locations:**
```
iboot-system/src/main/java/com/iboot/system/application/mapper/system/
├── UserMapper.java      # User mapping
├── DeptMapper.java      # Department mapping (tree support)
├── RoleMapper.java      # Role mapping
├── MenuMapper.java      # Menu mapping (tree support)
├── PostMapper.java      # Post mapping
├── DictMapper.java      # Dictionary mapping
└── ConfigMapper.java    # Configuration mapping

iboot-job/src/main/java/com/iboot/job/application/mapper/job/JobMapper.java
iboot-notify/src/main/java/com/iboot/notify/application/mapper/message/MessageMapper.java
iboot-notify/src/main/java/com/iboot/notify/application/mapper/message/MessageTemplateMapper.java
iboot-file/src/main/java/com/iboot/file/application/mapper/system/FileMapper.java
```

Announcements (`NoticeMapper`) use a MyBatis persistence mapper in `iboot-notify`, not a MapStruct
application-layer mapper.

**Usage example:**
```java
@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface UserMapper {

    // DTO to Entity
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "avatar", defaultValue = "")
    User toEntity(CreateUserRequest request);

    // Entity to DTO
    @Mapping(target = "roleNames", source = "roles")
    UserResponse toResponse(User user);

    // List mapping (automatic iteration)
    List<UserResponse> toResponseList(List<User> users);
}
```

**Common annotations:**

| Annotation | Description | Example |
|------|------|------|
| `@Mapping(source, target)` | Field mapping | `@Mapping(source = "userName", target = "username")` |
| `@Mapping(ignore = true)` | Ignore a field | `@Mapping(target = "id", ignore = true)` |
| `@Mapping(defaultValue)` | Default value | `@Mapping(target = "status", defaultValue = "1")` |
| `@Mappings` | Multiple mappings | `@Mappings({@Mapping(...), @Mapping(...)})` |
| `@Named` | Custom mapping method | `@Mapping(qualifiedByName = "formatDate")` |

**Notes:**
1. Mapping interfaces must be `interface`, not abstract classes
2. Fields with the same name are mapped automatically without `@Mapping`
3. For complex objects, it is recommended to use the `source` attribute to name the source field explicitly
4. Generated implementation code is under `target/generated-sources/annotations/`

## DDD Layered Architecture

### 9.11 Overall Architecture

> `iboot-ai` uses the same four layers: chat, quota and knowledge-base ingestion/retrieval/RAG mainly
> live in the application layer; the knowledge-base domain model is in the domain layer; model calls,
> Redis, MySQL, Elasticsearch, Silo, OCR and authorization are in the infrastructure layer.

```
┌─────────────────────────────────────────────────────────┐
│                    Interfaces Layer                      │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐     │
│  │ Controller  │  │    DTO      │  │  Response   │     │
│  │   (REST)    │  │  (Request)  │  │   (VO)      │     │
│  └─────────────┘  └─────────────┘  └─────────────┘     │
├─────────────────────────────────────────────────────────┤
│                   Application Layer                      │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐     │
│  │ Application │  │    DTO      │  │  Event      │     │
│  │   Service   │  │  (App)      │  │  Publisher  │     │
│  └─────────────┘  └─────────────┘  └─────────────┘     │
├─────────────────────────────────────────────────────────┤
│                      Domain Layer                        │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐     │
│  │   Entity    │  │  Repository │  │   Domain    │     │
│  │   (Model)   │  │ (Interface) │  │   Service   │     │
│  └─────────────┘  └─────────────┘  └─────────────┘     │
├─────────────────────────────────────────────────────────┤
│                 Infrastructure Layer                     │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐     │
│  │ Repository  │  │   Mapper    │  │   PO/DO     │     │
│  │   (Impl)    │  │   (XML)     │  │             │     │
│  └─────────────┘  └─────────────┘  └─────────────┘     │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐     │
│  │  Security   │  │   External  │  │   Config    │     │
│  │   (JWT)     │  │   Service   │  │             │     │
│  └─────────────┘  └─────────────┘  └─────────────┘     │
└─────────────────────────────────────────────────────────┘
```

### 9.11 Package Structure

```
com.iboot.system
├── IBootSystemApplication.java          # Bootstrap class
├── application/                         # Application layer: use-case orchestration, transaction boundaries
│   ├── service/                         # Users, roles, menus, departments, posts, dictionaries, parameters, statistics
│   └── dto/                             # Application DTOs and command objects
├── domain/                              # Domain layer: no external framework dependencies
│   ├── model/                           # Entities and value objects
│   ├── repository/                      # Repository interfaces
│   ├── service/                         # Domain services
│   └── event/                           # Domain events
├── infrastructure/                      # Infrastructure layer
│   ├── persistence/                     # MyBatis Mappers, POs and converters
│   ├── repository/                      # Repository implementations
│   ├── security/                        # JWK verification, sessions and access-denied handling
│   ├── cache/                           # Two-level cache
│   ├── external/                        # External service clients
│   └── config/                          # MyBatis, Redis, Swagger and other configuration
├── interfaces/                          # Interfaces layer
│   ├── controller/system/               # System-domain controllers
│   ├── dto/                             # Request/response DTOs
│   └── vo/                              # View objects
└── common/                              # Exceptions, constants, enums, utilities and global configuration
```

Files, messages, jobs, approvals, monitoring and authentication are independent modules, each following
the same four layers; this tree describes only the system domain. The full module and port list is in
[23 Microservice Foundation Guide §8.1](./23-microservice-foundation-guide.md).

### 9.12 Layer Responsibilities

#### Interfaces Layer

**Responsibilities:**
- Receive HTTP requests, validate parameters and convert formats
- Call application services to process business logic
- Return a unified response format
- Handle authentication and authorization

**Example:**
```java
@RestController
@RequestMapping("/api/user")
public class UserController {

    @Autowired
    private UserService userService;

    @PostMapping
    public Result<UserResponse> createUser(@Valid @RequestBody CreateUserRequest request) {
        UserResponse response = userService.createUser(request);
        return Result.success(response);
    }
}
```

#### Application Layer

**Responsibilities:**
- Orchestrate business processes
- Call domain services and repositories
- Manage transactions
- Publish domain events

**Example:**
```java
@Service
@Transactional
public class UserService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    public UserResponse createUser(CreateUserRequest request) {
        // Check whether the username exists
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new BusinessException("Username already exists");
        }

        // Create the user entity
        User user = User.builder()
            .username(request.getUsername())
            .password(passwordEncoder.encode(request.getPassword()))
            .nickname(request.getNickname())
            .email(request.getEmail())
            .deptId(request.getDeptId())
            .status(1)
            .build();

        // Save the user
        userRepository.save(user);

        // Return the response DTO
        return convertToResponse(user);
    }
}
```

#### Domain Layer

**Responsibilities:**
- Implement core business logic
- Define the domain model and rules
- Define repository interfaces

**Example:**
```java
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class User {

    private Long id;
    private String username;
    private String password;
    private String nickname;
    private String email;
    private String phone;
    private Integer gender;
    private String avatar;
    private Integer userType;
    private Long deptId;
    private Integer status;
    private String loginIp;
    private LocalDateTime loginTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Integer deleted;
    private String remark;

    /**
     * Domain method: update user information
     */
    public void updateProfile(String nickname, String email, String phone) {
        this.nickname = nickname;
        this.email = email;
        this.phone = phone;
    }

    /**
     * Domain method: update the password
     */
    public void updatePassword(String newPassword) {
        this.password = newPassword;
    }
}
```

#### Infrastructure Layer

**Responsibilities:**
- Implement repository interfaces
- Persist data
- Call external services
- Provide technical support

**Example:**
```java
@Repository
public class UserRepositoryImpl implements UserRepository {

    @Autowired
    private UserMapper userMapper;

    @Override
    public User findById(Long id) {
        UserPO po = userMapper.selectById(id);
        return convertToDomain(po);
    }

    @Override
    public void save(User user) {
        UserPO po = convertToPO(user);
        if (user.getId() == null) {
            userMapper.insert(po);
            user.setId(po.getId());
        } else {
            userMapper.update(po);
        }
    }

    @Override
    public boolean existsByUsername(String username) {
        return userMapper.existsByUsername(username) > 0;
    }
}
```

## Core Module Design

### 9.13 User Management Module

**Features:**
- User CRUD operations
- User role assignment
- User status management
- User information management

**Flow:**
```
┌─────────────┐     ┌─────────────┐     ┌─────────────┐
│  Controller │────►│ Application │────►│   Domain    │
│             │     │   Service   │     │  Repository │
└─────────────┘     └─────────────┘     └──────┬──────┘
                                               │
                                               ▼
                                       ┌─────────────┐
                                       │  Mapper     │
                                       │  (SQL)      │
                                       └─────────────┘
```

### 9.14 Role Permission Module

**Features:**
- Role CRUD operations
- Role permission assignment (menu permissions, data permissions)
- Role status management

**Data scope ranges:**
| Value | Description | SQL filter |
|------|------|----------|
| 1 | All data | No filter |
| 2 | Custom | IN (dept_ids) |
| 3 | Own department | dept_id = current_dept |
| 4 | Own department and below | dept_id IN (current_dept_and_children) |
| 5 | Self only | id = current_user_id |

### 9.15 Menu Management Module

**Features:**
- Menu tree management
- Menu types (directory/menu/button)
- Menu permission identifiers

**Menu types:**
| Type | Description | Example |
|------|------|------|
| 1 | Directory | System Management |
| 2 | Menu | User Management |
| 3 | Button | Create, edit, delete |

### 9.16 Department Management Module

**Features:**
- Department tree management
- Department leader information
- Department status management

### 9.17 Dictionary Management Module

**Features:**
- Dictionary type management
- Dictionary data management
- Dictionary caching

**Preset dictionaries:**
| Dictionary type | Values | Description |
|----------|--------|------|
| user_gender | 0/1/2 | Gender |
| user_status | 0/1 | Status |
| yes_no | 0/1 | Yes/no |

### 9.17.1 Data Backup Module

**Layered implementation:**

| Layer | Class | Responsibility |
|---|---|---|
| interfaces | `BackupController` | Backup record, manual trigger, restore drill and summary APIs (in `iboot-job` since phase 2) |
| application | `BackupApplicationService` | Concurrency gate, state machine, export→checksum→encrypt→store orchestration |
| application | `RestoreDrillService` | Decryption and checksum validation, drill database rebuild, per-table row-count comparison |
| application | `RestoreTargetGuard` | Enforce the drill database prefix, reject the business database and invalid identifiers |
| domain | `BackupExecutor` | Export, restore, create-database and row-count SPI |
| domain | `BackupRecord` / `RestoreRecord` | Backup and drill state machines, row-count snapshots and difference models |
| infrastructure | `BackupCipher` | AES-256-GCM streaming encryption/decryption with a self-describing header |
| infrastructure | `CommandRunner` / `MysqldumpBackupExecutor` | External command execution and `mysqldump`/`mysql` adaptation |
| infrastructure | `BackupTask` | Quartz task entry `backupTask.run` |

**Backup pipeline:**

```text
mysqldump stdout
  -> DigestOutputStream computes the plaintext SHA-256
  -> AES-256-GCM encryption
  -> temporary file (Silo upload needs a known size)
  -> FileStorageStrategy.save
  -> update db_backup_record
```

**Key design decisions:**

- **Decoupled execution environment**: commands are passed as a list to `CommandRunner`, which defaults to `docker exec` into `iboot-mysql`; cloud environments can substitute an in-image client or a cloud database API without changing orchestration or validation.
- **Passwords never on the command line**: the password is passed only through the `MYSQL_PWD` process environment; error messages are sanitized of passwords and the master key before persistence.
- **Restore guard**: the target database is fixed to `iboot_restore_drill`, must match the `iboot_restore_` prefix and must not equal the business database; the API does not accept a client target database name.
- **Validate before DDL**: the drill database is rebuilt only after decryption, GCM authentication and the plaintext checksum all pass, so corrupted ciphertext never produces DDL.
- **Visible failures**: failed records store a sanitized error; runs left in a running state by a timeout are reset to failed on the next trigger.

## Security Architecture

### 9.18 Authentication Flow

```
┌─────────────┐     ┌─────────────┐     ┌─────────────┐
│   Client    │     │   Filter    │     │ Authenticator│
└──────┬──────┘     └──────┬──────┘     └──────┬──────┘
       │                   │                   │
       │ 1.Login request   │                   │
       │──────────────────►│                   │
       │                   │                   │
       │                   │ 2.Validate credentials │
       │                   │──────────────────►│
       │                   │                   │
       │                   │                   │3.Generate Token
       │                   │                   │
       │ 4.Return Token    │                   │
       │◄──────────────────│                   │
       │                   │                   │
       │ 5.Subsequent requests carry Token │
       │──────────────────►│                   │
       │                   │                   │
       │                   │ 6.Validate Token  │
       │                   │──────────────────►│
       │                   │                   │
       │                   │ 7.Set context     │
       │                   │◄──────────────────│
       │                   │                   │
       │ 8.Access resource │                   │
       │──────────────────►│                   │
```

### 9.19 Authentication and Session Configuration

| Configuration | Value | Description |
|--------|-----|------|
| OAuth2 access token | 30 minutes | Signed by `iboot-auth` with an RSA private key; resource servers verify with the JWK public key |
| OAuth2 refresh token | 30 minutes | Not issued to public clients; a 401 means the session is invalid |
| session-timeout | 30 | Redis sliding expiration (minutes) |
| jwt.legacy-enabled | false | Legacy symmetric-token compatibility is disabled |

### 9.20 Security Configuration Class

**SecurityConfig:**
```java
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // Disable CSRF
            .csrf(csrf -> csrf.disable())
            // Configure authorization
            .authorizeHttpRequests(auth -> auth
                // The allow-list comes from iboot.security.whitelist in application.yml
                // Login/logout/registration moved to iboot-auth; the admin side no longer permits /api/auth/**
                .requestMatchers("/swagger-ui/**").permitAll()
                .requestMatchers("/v3/api-docs/**").permitAll()
                .anyRequest().authenticated()
            )
            // Add the JWT filter
            .addFilterBefore(jwtAuthenticationFilter(),
                UsernamePasswordAuthenticationFilter.class)
            // Configure exception handling
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(jwtAuthenticationEntryPoint)
                .accessDeniedHandler(jwtAccessDeniedHandler)
            );
        return http.build();
    }
}
```

### 9.21 Password Hashing

The BCrypt password encoder is used:
```java
@Bean
public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
}
```

### 9.21.1 Transport Layer and Service-to-Service Authorization

Beyond application-layer JWT, the service boundary has three control layers:

1. **Transport layer**: service ports provide HTTPS only and require client certificates (`server.ssl.client-auth=need`). Service certificate EKUs include both `serverAuth` and `clientAuth`, so the same certificate serves as server identity and for outbound calls.
2. **Workload identity**: `iboot-service-authz` reads `spiffe://iboot.local/service/<name>` from the certificate URI SAN first and falls back to CN when no SPIFFE ID is present; it does not trust identity in request headers.
3. **Path-level authorization**: a matching rule with a caller outside the allow-list returns 403; when `opa-url` is non-empty, OPA makes the centralized decision, and request failures or timeouts are treated as denial.

For configuration, the call matrix, OPA policies and certificate rotation, see
[10 Backend Configuration §10.26.3](./10-backend-configuration.md) and
[27 TLS and Zero Trust Guide](./27-tls-zero-trust-guide.md).

## Cache Architecture

### 9.22 Two-Level Cache Design

iBoot uses L1 (Caffeine local cache) + L2 (Redis distributed cache) two-level caching for
high-performance cache support. For the detailed design, see [12 Two-Level Cache Design](./12-two-level-cache.md).

```
┌─────────────────────────────────────────────┐
│            Application layer                │
│  ┌───────────────────────────────────────┐ │
│  │           TwoLevelCache               │ │
│  │  ┌─────────────┐   ┌─────────────┐   │ │
│  │  │ L1 Cache    │   │ L2 Cache    │   │ │
│  │  │ (Caffeine)  │◄─►│ (Redis)     │   │ │
│  │  └─────────────┘   └─────────────┘   │ │
│  └───────────────────────────────────────┘ │
└─────────────────────────────────────────────┘
```

**Detailed documentation:**
- [12 Two-Level Cache Design](./12-two-level-cache.md) - Complete cache architecture, core components, strategies, distributed consistency, usage guide, monitoring and optimization

### 9.23 Cache Strategies

| Strategy | Description | Use case |
|------|------|----------|
| L1 cache | In-application cache, fastest | Hot data, configuration data |
| L2 cache | Distributed cache, shareable | User sessions, business data |
| Cache synchronization | Redis Pub/Sub notifications | Multi-instance cache invalidation |

### 9.24 Redis Configuration

```yaml
spring:
  data:
    redis:
      host: ${REDIS_HOST:localhost}
      port: ${REDIS_PORT:6379}
      username: ${REDIS_USERNAME:iboot_system}
      password: ${REDIS_PASSWORD}
      ssl:
        enabled: ${REDIS_SSL_ENABLED:true}
      database: 0
      timeout: 10s
      lettuce:
        pool:
          min-idle: 0
          max-idle: 8
          max-active: 8
          max-wait: -1ms
```

Redis accepts only TLS and ACL authentication; credentials are injected per service and per component
from `MYSQL_*`/`REDIS_*`/`NACOS_*`. The full account matrix is in
[docs/zh/27 §13](./27-tls-zero-trust-guide.md).

## SSE Push Architecture

### 9.25 SSE Push Overview

iBoot uses SSE (Server-Sent Events) to push real-time messages from the server to clients. SSE is an
HTTP-based server push protocol that uses `text/event-stream` over a long-lived connection for
one-way server-to-client data transfer.

**Technology rationale:**

| Comparison | SSE | WebSocket |
|--------|-----|-----------|
| Protocol | HTTP | Separate protocol |
| Direction | One-way (server→client) | Bidirectional |
| Connection setup | Simple HTTP request | Requires a handshake |
| Reconnection | Native support | Must be implemented manually |
| Best for | Message push, real-time notifications | Real-time chat, online games |

**Features:**
- Real-time message push: new messages are pushed to clients immediately
- Message read notifications: read status synchronized across clients
- Online presence: real-time count of online users
- Heartbeat keepalive: automatic heartbeats keep the connection active
- Reconnection: automatic client reconnection
- Cluster support: multi-instance message broadcast through Redis Pub/Sub

### 9.26 SSE Push Architecture Design

```
┌─────────────────────────────────────────────────────────────────┐
│                      Client (Browser)                            │
│  ┌─────────────────────────────────────────────────────────┐    │
│  │              SSE Client (eventsource.ts)                │    │
│  │  - Automatic reconnection (3s)                          │    │
│  │  - Event listeners (heartbeat/message/read)             │    │
│  │  - Token authentication (?t=xxx)                        │    │
│  └─────────────────────────────────────────────────────────┘    │
└─────────────────────────────────────────────────────────────────┘
                              │
                              │ HTTP + SSE (?t=JWT_TOKEN)
                              ▼
┌─────────────────────────────────────────────────────────────────┐
│                      Spring Boot App                             │
│  ┌──────────────────┐  ┌──────────────────┐  ┌──────────────┐  │
│  │  PushEndpoint    │  │ PushEventService │  │SseEmitterMgr │  │
│  │  - /connect      │  │ - sendToUser()   │  │ - connect()  │  │
│  │  - /status       │  │ - sendToUsers()  │  │ - send()     │  │
│  │                  │  │ - broadcast()    │  │ - disconnect()│ │
│  └──────────────────┘  └──────────────────┘  └──────────────┘  │
│           │                      │                      │       │
│           ▼                      ▼                      ▼       │
│  ┌─────────────────────────────────────────────────────────┐    │
│  │              CloudEvents / Transaction Events           │    │
│  │  - MessageSentEvent  → MessagePushListener             │    │
│  │  - MessageReadEvent  → MessagePushListener             │    │
│  └─────────────────────────────────────────────────────────┘    │
└─────────────────────────────────────────────────────────────────┘
                              │
              ┌───────────────┼───────────────┐
              │               │               │
              ▼               ▼               ▼
┌──────────────────┐ ┌──────────────────┐ ┌──────────────────┐
│    Redis Pub/Sub │ │   MySQL/ES       │ │  PushMetrics     │
│  - Channel:      │ │  - Message persistence │ │  - Connection count │
│ iboot:push:events│ │  - History queries     │ │  - Push success rate │
└──────────────────┘ └──────────────────┘ └──────────────────┘
```

### 9.27 Core Components

| Component | Class | Responsibility |
|------|------|------|
| SSE endpoint | `PushEndpoint` | SSE connection entry, handles `/api/push/connect` and `/api/push/status` |
| Connection manager | `SseEmitterManager` | Manages all SSE connections (pool, send, disconnect) |
| Push service | `PushEventService` | Push event service supporting unicast, multicast and broadcast |
| Redis broadcaster | `RedisPushEventBroadcaster` | Redis cluster event broadcaster |
| Message listener | `MessagePushListener` | Listens to business events and triggers pushes |
| Configuration properties | `PushProperties` | Push configuration properties |
| Push event | `PushEvent` | Push event data model (CloudEvents-compatible) |

### 9.28 Push Modes

| Mode | Description | Use case | Method |
|------|------|----------|------|
| Unicast | Send to a single user | Private message notification | `sendToUser(userId, event)` |
| Multicast | Send to multiple users | Group notification | `sendToUsers(userIds, event)` |
| Broadcast | Send to all online users | System announcement | `broadcast(event)` |

### 9.29 Push Event Types

| Event type | Source | Data format | Description |
|---------|---------|---------|------|
| `com.iboot.push.connection.established` | `/api/push/connect` | `{userId, connectedAt, onlineCount}` | Connection established |
| `com.iboot.push.new.message` | `/api/messages` | `{messageId, title, content, messageType, priority, senderId, sentAt}` | New message push |
| `com.iboot.push.message.read` | `/api/messages/read` | `{messageId, userId, readAt}` | Message read notification |
| `com.iboot.push.system.notification` | `/api/system` | `{title, content, type}` | System notification |
| `heartbeat` | `/api/push/connect` | `ping` | Heartbeat (30-second interval) |

### 9.30 Push Flow

```
1. User A sends a message to user B
   │
   ▼
2. MessageApplicationService saves the message
   │
   ▼
3. Publishes a MessageSentEvent (@ApplicationEventPublisher)
   │
   ▼
4. MessagePushListener receives the event (@TransactionalEventListener)
   │
   ▼
5. PushEventService builds a PushEvent
   │
   ▼
6. SseEmitterManager sends an SSE message to user B
   │
   ▼
7. User B's browser receives and displays the notification
```

### 9.31 Redis Cluster Support

In multi-instance deployments, Redis Pub/Sub provides cross-instance message push:

```yaml
iboot:
  push:
    enabled: true
    # Broadcaster type: LOCAL (single node) or REDIS (cluster)
    broadcaster: redis
    # SSE configuration
    sse:
      timeout: 300000        # Connection timeout (5 minutes)
      heartbeat-interval: 30000  # Heartbeat interval (30 seconds)
    # Redis configuration
    redis:
      channel: iboot:push:events
```

**Cluster push flow:**
1. User A is connected to instance 1, and user B is connected to instance 2
2. User A sends a message to user B
3. `PushEventService` on instance 1 finds that user B is not on this instance
4. It broadcasts the event to the `iboot:push:events` channel through Redis Pub/Sub
5. Instance 2 receives the event and pushes it to user B

### 9.32 Monitoring Metrics

| Metric name | Type | Description |
|---------|------|------|
| `push_connection_active` | Gauge | Current active SSE connections |
| `push_event_sent` | Counter | Successful push event sends |
| `push_event_failed` | Counter | Failed push event sends |

For implementation details, see [15 SSE Push Integration](./15-sse-push.md).

## Database Design

### 9.33 Data Source Configuration

```yaml
spring:
  datasource:
    type: com.alibaba.druid.pool.DruidDataSource
    druid:
      driver-class-name: com.mysql.cj.jdbc.Driver
      url: jdbc:mysql://${MYSQL_HOST:localhost}:${MYSQL_PORT:3306}/iboot?${MYSQL_SSL_PARAMS:sslMode=VERIFY_IDENTITY&requireSSL=true&serverTimezone=UTC&characterEncoding=utf8}
      username: ${MYSQL_USERNAME:iboot_system}
      password: ${MYSQL_PASSWORD}
      initial-size: 5
      min-idle: 5
      max-active: 20
      max-wait: 60000
      filters: stat,wall,slf4j
```

Accounts are per-service MySQL accounts (`iboot_system`, `iboot_ai` and others), with table-level grants
applied by `scripts/mysql-grants-init.sh`; services do not execute DDL.

### 9.34 MyBatis Configuration

```yaml
mybatis:
  type-aliases-package: com.iboot.system.infrastructure.persistence.po
  mapper-locations: classpath:mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true
    cache-enabled: true
    lazy-loading-enabled: true
    aggressive-lazy-loading: false
```

### 9.35 Flyway Migrations

Business services do not run migrations (`spring.flyway.enabled=false`); database creation and all table
structures are executed centrally by `iboot-db-init`:

```yaml
spring:
  flyway:
    enabled: false
```

Migration scripts are in `iboot-db-init/src/main/resources/db/migration/`, for example
`V1__baseline.sql` and `V2__ops_console_config.sql`. When adding a table or column, change only that
directory; do not let business services maintain their own migrations.

## API Design Conventions

### 9.36 Fine-Grained API Versioning

The iBoot project uses Spring Framework 7.0+ fine-grained API versioning, specifying the API version
through a request header instead of a URL path.

#### Architecture Design

**Configuration layer:**
```java
@Configuration
public class ApiVersionConfig implements WebMvcConfigurer {
    @Override
    public void configureApiVersioning(ApiVersionConfigurer configurer) {
        configurer
            .useVersionResolver(new HeaderApiVersionResolver("Accept-Version"))
            .setVersionRequired(false);
    }
}
```

**Core components:**
| Component | Class | Responsibility |
|------|------|------|
| Version resolver | `HeaderApiVersionResolver` | Resolves the version from the `Accept-Version` header |
| Version configuration | `ApiVersionConfig` | Configures the version resolver and version requirement |
| Controller method | `@GetMapping(version = "1", ...)` | Declares the version in the mapping annotation |

#### Versioning Approach

| Feature | Description |
|------|------|
| Version header | `Accept-Version: 1` |
| Annotation | `@GetMapping(version = "1", value = "/list")` |
| Version optional | `setVersionRequired(false)` allows requests without a version |

#### Controller Implementation Example

```java
@RestController
@RequestMapping("/api/user")
public class UserController {

    // API v1 - query the user list
    @GetMapping(version = "1", value = "/list")
    public Result<PageResult<UserResponse>> list(...) {
        // API v1 implementation
    }

    // API v2 - extended data structure
    @GetMapping(version = "2", value = "/list")
    public Result<PageResult<UserResponseV2>> listV2(...) {
        // API v2 implementation (returns the extended data structure)
    }

    // Endpoint without a version - applies to all versions
    @PostMapping
    public Result<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        // No version specified; applies to all versions
    }
}
```

#### Version Compatibility Strategy

| Strategy | Description |
|------|------|
| Backward compatibility | New API versions should remain backward compatible where possible |
| Default version | When no version is specified, the latest version is used |
| Multi-version coexistence | Keep old versions for at least 3 months before deprecation |
| Deprecation notice | Announce deprecation in advance to give callers migration time |

#### Comparison with Traditional URL Path Versioning

| Approach | Example | Advantages | Disadvantages |
|------|------|------|------|
| Header versioning | `Accept-Version: 1` + `/api/user` | Clean URLs, easy to maintain | Less obvious when debugging |
| URL path versioning | `/api/v1/user` | Visually obvious | Redundant URLs; version upgrades require route changes |

iBoot uses header versioning to keep URLs clean and stable.

### 9.37 RESTful Conventions

| Method | Path | Description |
|------|------|------|
| GET | /api/user/list | Get the user list |
| GET | /api/user/{id} | Get user details |
| POST | /api/user | Create a user |
| PUT | /api/user | Update a user |
| DELETE | /api/user/{id} | Delete a user |

### 9.38 Unified Response Format

```java
@Data
public class Result<T> {
    private Integer code;
    private String message;
    private T data;
    private Long timestamp;

    public static <T> Result<T> success(T data) {
        Result<T> result = new Result<>();
        result.setCode(200);
        result.setMessage("success");
        result.setData(data);
        result.setTimestamp(System.currentTimeMillis());
        return result;
    }

    public static <T> Result<T> error(String message) {
        Result<T> result = new Result<>();
        result.setCode(500);
        result.setMessage(message);
        return result;
    }
}
```

### 9.38 Paged Response Format

```java
@Data
public class PageResult<T> {
    private List<T> list;
    private Long total;
    private Integer page;
    private Integer size;
    private Integer pages;
}
```

### 9.39 OpenAPI Documentation Configuration

```java
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
            .info(new Info()
                .title("iBoot API")
                .version("1.0.0")
                .description("iBoot general management system API documentation"))
            .addSecurityItem(new SecurityRequirement()
                .addList("Bearer Authentication"))
            .components(new Components()
                .addSecuritySchemes("Bearer Authentication",
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")));
    }
}
```

## Logging and Monitoring

### 9.40 Logging Configuration

```yaml
logging:
  level:
    root: INFO
    com.iboot.system: DEBUG
```

**Logback configuration:**
```xml
<configuration>
    <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{50} - %msg%n</pattern>
        </encoder>
    </appender>

    <appender name="FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>logs/iboot-system.log</file>
        <rollingPolicy class="ch.qos.logback.core.rolling.TimeBasedRollingPolicy">
            <fileNamePattern>logs/iboot-system.%d{yyyy-MM-dd}.log</fileNamePattern>
            <maxHistory>30</maxHistory>
        </rollingPolicy>
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{50} - %msg%n</pattern>
        </encoder>
    </appender>

    <appender name="KAFKA" class="com.iboot.logging.KafkaAppender">
        <enabled>${KAFKA_LOGGING_ENABLED}</enabled>
        <bootstrapServers>${KAFKA_BOOTSTRAP_SERVERS}</bootstrapServers>
        <securityProtocol>${KAFKA_SECURITY_PROTOCOL}</securityProtocol>
        <topic>iboot-logs</topic>
        <ringBufferSize>8192</ringBufferSize>
    </appender>

    <root level="INFO">
        <appender-ref ref="CONSOLE"/>
        <appender-ref ref="FILE"/>
        <appender-ref ref="KAFKA"/>
    </root>
</configuration>
```

### 9.41 Actuator Monitoring Configuration

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,beans,env,configprops,mappings,logfile,threaddump,caches,scheduledtasks,conditions,prometheus
      base-path: /actuator
  endpoint:
    health:
      show-details: always
      roles: ADMIN
  metrics:
    tags:
      application: iboot-system
      namespace: default
```

### 9.42 Business Log Aspect

```java
@Aspect
@Component
public class LogAspect {

    @Around("@annotation(log)")
    public Object around(ProceedingJoinPoint point, Log log) throws Throwable {
        long startTime = System.currentTimeMillis();

        // Record request parameters
        String params = Arrays.toString(point.getArgs());

        // Execute the method
        Object result = point.proceed();

        // Record execution time
        long endTime = System.currentTimeMillis();
        long costTime = endTime - startTime;

        // Save the operation log
        saveOperLog(log, params, result, costTime);

        return result;
    }
}
```

## Scheduled Jobs

### 9.43 Quartz Configuration

Quartz exists only in `iboot-job`; `iboot-system` has removed the Quartz dependency and configuration.
The configuration below is from `iboot-job/src/main/resources/application.yml`:

```yaml
spring:
  quartz:
    job-store-type: jdbc
    jdbc:
      initialize-schema: never
    scheduler-name: iBootScheduler
    overwrite-existing-jobs: true
    wait-for-jobs-to-complete-on-shutdown: true
    properties:
      org.quartz.jobStore.tablePrefix: QRTZ_
      org.quartz.jobStore.isClustered: true
      org.quartz.jobStore.misfireThreshold: 60000
      org.quartz.threadPool.threadCount: 10
```

### 9.44 Job Execution Flow

```
┌─────────────┐     ┌─────────────┐     ┌─────────────┐
│  Scheduler  │────►│    Job      │────►│  Executor   │
│  (Quartz)   │     │  (Bean)     │     │  (Util)     │
└─────────────┘     └─────────────┘     └─────────────┘
```

### 9.45 Job Implementation Example

```java
@Component
public class SampleTask {

    @Async
    public void run(String params) {
        log.info("Scheduled job executed, params: {}", params);
        // Business logic
    }
}
```

## File Storage

File upload, download, preview and the storage SPI are handled by the independent `iboot-file` service;
`iboot-system` keeps only business-side file references and proxy entries. The following are the key
implementation points of the file service.

### 9.46 Silo Configuration

```yaml
silo:
  endpoint: ${IBOOT_FILE_SILO_ENDPOINT:https://localhost:9000}
  access-key: ${IBOOT_FILE_SILO_ACCESS_KEY}
  secret-key: ${IBOOT_FILE_SILO_SECRET_KEY}
  bucket-name: iboot-files
```

### 9.47 File Upload Flow

```
┌─────────────┐     ┌─────────────┐     ┌─────────────┐
│   Client    │     │   Backend   │     │   Silo      │
└──────┬──────┘     └──────┬──────┘     └──────┬──────┘
       │                   │                   │
       │ 1.Upload file     │                   │
       │──────────────────►│                   │
       │                   │                   │
       │                   │ 2.Generate presigned URL │
       │                   │──────────────────►│
       │                   │                   │
       │ 3.Return upload URL │                 │
       │◄──────────────────│                   │
       │                   │                   │
       │ 4.Upload directly to Silo │          │
       │──────────────────────────────────────►│
       │                   │                   │
       │ 5.Upload completion callback │       │
       │──────────────────►│                   │
       │                   │                   │
       │                   │ 6.Save file information │
       │                   │──────────────────►│
```

## Search Engine

Full-text search is handled by `iboot-notify` (announcements and messages), and vector retrieval for
knowledge-base RAG is handled by `iboot-ai`; `iboot-system` no longer maintains Elasticsearch indexes
directly. The configuration below is used according to service ownership.

### 9.48 Elasticsearch Configuration

```yaml
elasticsearch:
  uris: https://localhost:9200
  connect-timeout: 5s
  socket-timeout: 30s
```

### 9.49 Log Index

Runtime logs are written by the Elasticsearch Java client to the `iboot-logs-*` index pattern (rolling
daily), not through Spring Data ES annotations. Field mappings, index templates and query methods are in
[docs/zh/11 §11.11](./11-observability.md).

## Related Documentation

### 9.50 Cache Architecture Details

- **[12 Two-Level Cache Design](./12-two-level-cache.md)** - Complete two-level cache design, including:
  - Cache architecture (read flow, write flow, invalidation flow)
  - Core components (TwoLevelCacheManager, TwoLevelCache, CacheEvictMessageListener)
  - Cache strategies and annotations
  - Distributed cache consistency (Redis Pub/Sub)
  - Cache monitoring and performance optimization
  - Common solutions (penetration, breakdown, avalanche)

### 9.51 Observability Details

- **[11 Observability](./11-observability.md)** - Complete monitoring, logging and alerting design, including:
  - Monitoring architecture (Prometheus + Thanos + Grafana)
  - Metrics (Micrometer + Actuator)
  - Logging (Logback + ELK Stack)
  - Alerting (Alertmanager)
  - Grafana dashboards
  - Thanos long-term storage
