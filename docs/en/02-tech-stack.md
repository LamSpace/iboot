# 02 Tech Stack

> Language: [English](./02-tech-stack.md) · [中文](../zh/02-技术栈.md)

## Table of Contents

1. [Introduction](#introduction)
2. [Frontend Stack](#frontend-stack)
3. [Backend Stack](#backend-stack)
4. [Database and Middleware](#database-and-middleware)
5. [Operations and Deployment](#operations-and-deployment)
6. [Monitoring and Observability](#monitoring-and-observability)
7. [Technology Rationale](#technology-rationale)
8. [Version Compatibility](#version-compatibility)
9. [Related Documentation](#related-documentation)

## Introduction

The iBoot project uses a modern frontend/backend separation architecture. Its technology choices were
made carefully to provide an efficient, secure and extensible enterprise management system. This
chapter describes each technology and the reason it was chosen.

## Frontend Stack

### 2.1 Core Frameworks

| Technology | Version | Description |
|------|------|------|
| Vue 3 | 3.x | Progressive JavaScript framework using the Composition API |
| TypeScript | ~5.4 | Superset of JavaScript with static type checking |
| Vite | 5.x | Next-generation frontend build tool with instant hot updates |

**Vue 3 core features:**
- **Composition API**: a more flexible way to reuse logic, with the `setup()` syntax sugar
- **Reactivity system**: Proxy-based reactive tracking with better performance
- **Teleport component**: renders a child node's DOM at a specified location
- **Suspense async components**: native support for async component loading states

**TypeScript type safety:**
- Complete type inference
- Interface definitions and type constraints
- Compile-time error checking
- Better IDE IntelliSense

**Vite build advantages:**
- Instant startup based on ES modules
- HMR (hot module replacement) without a refresh
- Multi-framework support (Vue, React, Svelte and more)
- Optimized production builds

### 2.2 State Management

| Technology | Description |
|------|------|
| Pinia | The lightweight state management library officially recommended for Vue 3 |

**Pinia features:**
- A simpler API design than Vuex
- Full TypeScript support
- Modular store design
- Supports both the Vue 3 Composition API and Options API
- Lightweight (about 1KB)
- Supports devtools debugging

### 2.3 Routing

| Technology | Version | Description |
|------|------|------|
| Vue Router | 4.x | The official router for Vue.js |

**Vue Router core features:**
- Nested route/view configuration
- Route lazy loading (code splitting)
- Route guards (navigation hooks)
- Route and query parameters
- Declarative and programmatic navigation
- Route metadata (Meta) support

### 2.4 UI Component Library

| Technology | Version | Description |
|------|------|------|
| Element Plus | 2.x | Component library for Vue 3 |

**Element Plus core components:**
- **Layout components**: Container, Layout, Spacing
- **Form components**: Form, Input, Select, Checkbox, Radio, Upload
- **Data display**: Table, Tree, Pagination, Badge
- **Navigation components**: Menu, Tabs, Breadcrumb
- **Feedback components**: Dialog, Message, Notification, Loading
- **Business components**: DatePicker, Cascader, Transfer

### 2.5 Networking

| Technology | Description |
|------|------|
| Axios | Promise-based HTTP client |
| @vueuse/core | Vue 3 Composition API utility collection |

**Axios wrapper features:**
- Unified request/response interceptors
- Automatic authentication token injection
- Unified error handling and notifications
- Request retry support
- File upload/download support

### 2.6 Visualization and Animation

| Technology | Description |
|------|------|
| Three.js | WebGL 3D rendering library |
| ECharts | Charting library (optional) |

### 2.7 Development Tools

| Technology | Description |
|------|------|
| ESLint | JavaScript code linter |
| Prettier | Code formatter |
| Stylelint | CSS linter |

### 2.8 Internationalization

| Technology | Version | Description |
|------|------|------|
| vue-i18n | 9.x | Vue 3 i18n plugin with Composition API support |

**vue-i18n core features:**
- **Composition API support**: the `useI18n()` composable
- **Modular language packs**: translation files split by feature module
- **Lazy loading**: language packs loaded on demand
- **Plural forms**: plural rules for multiple languages
- **Date/time formatting**: `Intl.DateTimeFormat` integration
- **Reactive rendering optimization**: reactive locale switching

**Language pack structure:**
```
src/locales/
├── zh-CN/
│   ├── common.json        # Common vocabulary
│   ├── login.json         # Login page
│   ├── system/            # System management module
│   │   ├── user.json
│   │   └── role.json
│   └── message/           # Message module
│       ├── message-center.json
│       └── notice.json
├── en-US/
│   └── (same structure)
└── index.ts               # i18n configuration entry
```

**Usage example:**
```typescript
import { useI18n } from 'vue-i18n'

const { t } = useI18n()

// Basic translation
t('login.title')

// Parameterized translation
t('common.welcome', { username: 'John' })

// Plural forms
t('common.item_count', { count: 5 })
```

## Backend Stack

### 2.8 Core Frameworks

| Technology | Version | Description |
|------|------|------|
| Spring Boot | 4.0.3 | Enterprise Java application framework |
| Spring Security | 7.0.x | Security and authentication framework |
| Spring Web | 7.0.x | RESTful API support |
| Spring Validation | 7.0.x | Parameter validation framework |
| Spring AOP | 7.0.x | Aspect-oriented programming |
| Spring Actuator | 4.0.3 | Application monitoring endpoints |

**Spring Boot core features:**
- **Auto-configuration**: configures beans based on classpath dependencies
- **Starter dependencies**: simplifies Maven/Gradle configuration
- **Embedded server**: supports Tomcat, Jetty and Undertow
- **Production-ready features**: metrics, health checks and externalized configuration
- **Zero XML configuration**: pure Java Config
- **Dependency injection (DI) and inversion of control (IoC)**: the IoC container manages bean lifecycles

**Spring Boot starter dependencies:**
```xml
<!-- Web application development -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
</dependency>

<!-- Security authentication -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-security</artifactId>
</dependency>

<!-- Parameter validation -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-validation</artifactId>
</dependency>

<!-- AOP support -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-aop</artifactId>
</dependency>

<!-- Application monitoring -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>

<!-- Scheduled jobs -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-quartz</artifactId>
</dependency>

<!-- Redis support -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-redis</artifactId>
</dependency>
```

### 2.8.1 Microservices and Messaging

| Technology | Version | Description |
|------|------|------|
| Spring Cloud | 2025.1.0 | Release train for service discovery, configuration, gateway and load balancing |
| Spring Cloud Alibaba | 2025.1.0.0 | The first SCA release line supporting Boot 4.0.x; centrally manages Nacos / Sentinel / Seata clients |
| Nacos | 3.3.0 (server) / 3.1.1 (client) | Registry and configuration center; configuration isolated by namespace / group |
| Sentinel | Dashboard 1.8.10 / client 1.8.9 | Gateway route rate limiting, cross-service circuit breaking and degradation, entry flow control; rules stored in Nacos |
| Seata | Server 2.6.0 / client 2.5.0 | AT and TCC distributed transactions; TC deployed separately, services propagate through `TX_XID` |
| RocketMQ | 5.5.0 (server) / 5.2.2 (client) | Reliable delivery, retries and dead letters for approval notification outbox |
| Kafka | 4.4.0 (KRaft) | Log buffering only (24h); does not share a broker with business events |
| Spring Cloud Gateway | 2025.1.0 | WebFlux gateway: routing, CORS, rate limiting and SSE passthrough |

Version locks, upgrade constraints and the "verify the version before adding an item" list are in
[ROADMAP §9](../../ROADMAP.md) (Chinese).

### 2.9 Security Frameworks

| Technology | Version | Description |
|------|------|------|
| Spring Security | 7.0.x | Authentication and access control framework |
| JJWT | 0.13.0 | JSON Web Token library |
| BCrypt | - | Password hashing function |

**Spring Security features:**
- **Role-based access control (RBAC)**: fine-grained permission management
- **Method-level security annotations**: @PreAuthorize, @PostAuthorize, @Secured
- **CSRF protection**: cross-site request forgery protection
- **CORS configuration**: cross-origin resource sharing
- **Authentication methods**: form authentication, JWT authentication, OAuth2 authentication

**JWT authentication details:**

JWT (JSON Web Token) is a stateless authentication mechanism with three parts:
- **Header**: token type and signing algorithm
- **Payload**: user information and claims
- **Signature**: signature verification

**JWT authentication flow:**
```
1. The user logs in and submits a username and password
2. The server validates the credentials and generates a JWT Token
   - Signs the Header and Payload with a private key
   - Sets the expiration time
3. The client stores the Token (localStorage/SessionStorage)
4. Subsequent requests carry the Token in the Authorization Header
   - Format: Bearer <token>
5. The server validates the Token
   - Verifies the signature
   - Checks expiration
   - Resolves user information into the SecurityContext
6. Token expiration handling
   - Sliding expiration (Redis controls the session)
   - Token refresh mechanism (optional)
```

**JWT configuration example:**
```yaml
jwt:
  secret: your-secret-key-minimum-256-bits-for-hs256
  expiration: 604800        # 7 days (seconds)
  session-timeout: 30       # 30-minute sliding expiration
  token-prefix: Bearer
  header: Authorization
```

**Password hashing:**
```java
@Bean
public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder(12); // 12 rounds
}
```

### 2.9.5 Internationalization

| Technology | Version | Description |
|------|------|------|
| Spring MessageSource | - | Spring internationalized message source |
| ResourceBundle | - | Java resource bundles |

**MessageSource configuration:**
```java
@Bean
public MessageSource messageSource() {
    ResourceBundleMessageSource source = new ResourceBundleMessageSource();
    source.setBasenames(
        "i18n/messages",           // Common messages
        "i18n/exception/exceptions", // Exception messages
        "i18n/business/business"    // Business messages
    );
    source.setDefaultEncoding("UTF-8");
    source.setCacheSeconds(3600);
    return source;
}

@Bean
public LocaleResolver localeResolver() {
    AcceptHeaderLocaleResolver resolver = new AcceptHeaderLocaleResolver();
    resolver.setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
    return resolver;
}
```

**Resource bundle structure:**
```
src/main/resources/i18n/
├── messages.properties            # Default messages
├── messages_zh_CN.properties      # Chinese messages
├── messages_en_US.properties      # English messages
├── exception/
│   ├── exceptions.properties
│   ├── exceptions_zh_CN.properties
│   └── exceptions_en_US.properties
└── business/
    ├── business.properties
    ├── business_zh_CN.properties
    └── business_en_US.properties
```

**Usage example:**
```java
// I18nUtil is a static utility class in iboot-kernel; no injection is needed

// Get a message
String msg = I18nUtil.getMessage("user.login.success");

// Message with parameters
String welcome = I18nUtil.getMessage("user.welcome", username);
```

**Detailed documentation:**
- **[17 i18n Design](./17-i18n-design.md)** - Frontend/backend internationalization architecture
- **[18 i18n Development Guide](./18-i18n-development-guide.md)** - Adding translation keys and using the t() function

### 2.10 Data Access Layer

| Technology | Version | Description |
|------|------|------|
| MyBatis | 3.5.x | Persistence framework |
| PageHelper | 2.1.1 | Pagination plugin |
| HikariCP | - | High-performance JDBC connection pool |
| Flyway | 11.14.1 | Database version management (managed by Boot 4.0.3) |
| Druid | 1.2.28 | Alibaba database connection pool |

**MyBatis core configuration:**
```yaml
mybatis:
  type-aliases-package: com.iboot.system.infrastructure.persistence.po
  mapper-locations: classpath:mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true  # Underscore to camel case
    cache-enabled: true                  # Enable the two-level cache
    lazy-loading-enabled: true           # Enable lazy loading
    log-impl: org.apache.ibatis.logging.slf4j.Slf4jImpl
```

**PageHelper pagination usage:**
```java
PageHelper.startPage(pageNum, pageSize);
List<User> list = userMapper.selectList(wrapper);
PageInfo<User> pageInfo = new PageInfo<>(list);
```

**Flyway migration scripts:**
```
iboot-db-init/src/main/resources/db/migration/
├── V1__baseline.sql              # Baseline schema and seed data
├── V2__ops_console_config.sql    # Incremental migration
├── ...
└── V17__sentinel_dashboard_https.sql
```

All modules share this migration set; service processes do not execute DDL. New tables or columns are
added only to `iboot-db-init`, then registered by table ownership in
[docs/zh/07](./07-database-design.md) and [docs/zh/23 §11.12](./23-microservice-foundation-guide.md).

**Druid connection pool configuration:**
```yaml
spring:
  datasource:
    type: com.alibaba.druid.pool.DruidDataSource
    druid:
      initial-size: 5            # Initial connections
      min-idle: 5                # Minimum idle connections
      max-active: 20             # Maximum active connections
      max-wait: 60000            # Maximum wait for a connection
      validation-query: SELECT 1
      test-while-idle: true
      test-on-borrow: false
      filters: stat,wall,slf4j   # Monitoring, firewall, logging
```

### 2.11 Cache Layer

| Technology | Version | Description |
|------|------|------|
| Redis | 8.x (image 8.8.4) | Distributed cache database |
| Caffeine | 3.1.8 | Local cache library |
| Spring Cache | - | Cache abstraction framework |

**Two-level cache architecture:**

For the detailed two-level cache design, see [12 Two-Level Cache Design](./12-two-level-cache.md).

```
┌─────────────────────────────────────────────┐
│              Application layer              │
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
- **[12 Two-Level Cache Design](./12-two-level-cache.md)** - Complete cache architecture, core components, strategies, distributed consistency, usage guide, monitoring and performance optimization, and common solutions (penetration/breakdown/avalanche)

**Redis data structures and use cases:**

| Data structure | Use case |
|----------|----------|
| String | Caching, counters, distributed locks |
| Hash | Object storage, shopping carts |
| List | Message queues, latest lists |
| Set | Deduplication, mutual friends |
| ZSet | Leaderboards, delay queues |
| Pub/Sub | Notifications, cache synchronization |

**Redis configuration:**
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

**Spring Cache annotations:**
```java
@Cacheable(value = "user", key = "#id")
public User getUserById(Long id) {
    return userRepository.findById(id);
}

@CachePut(value = "user", key = "#user.id")
public User updateUser(User user) {
    return userRepository.save(user);
}

@CacheEvict(value = "user", key = "#id")
public void deleteUser(Long id) {
    userRepository.deleteById(id);
}
```

### 2.12 Object Storage

| Technology | Version | Description |
|------|------|------|
| Silo | RELEASE.2026-11-12 | MinIO-compatible high-performance object storage (community fork) |

**Silo features:**
- **S3-compatible API**: supports the AWS S3 SDK
- **High performance**: read/write throughput up to 183GB/s
- **Distributed deployment**: erasure coding and data replicas
- **Multi-tenancy**: multiple users and buckets
- **Lifecycle management**: expiration and transition rules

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

**File upload flow:**

### 2.13 Concurrency and Threads

| Technology | Version | Description |
|------|------|------|
| Virtual Threads | JDK 25 (JEP 444) | Lightweight virtual threads with excellent performance in high-concurrency scenarios |
| Platform Threads | JDK 25 | Traditional OS threads with one-to-one mapping |

**Virtual thread architecture:**

```
┌─────────────────────────────────────────────┐
│        Application layer (Virtual Threads)  │
│  ┌─────────┐  ┌─────────┐  ┌─────────┐    │
│  │ VT #1   │  │ VT #2   │  │ VT #N   │    │
│  └────┬────┘  └────┬────┘  └────┬────┘    │
│       │           │           │           │
│       ▼           ▼           ▼           │
│  ┌─────────────────────────────────────┐  │
│  │   Carrier Thread (Platform)         │  │
│  └─────────────────────────────────────┘  │
└─────────────────────────────────────────────┘
```

**Virtual thread features:**
- **Lightweight**: a stack of only a few KB; millions of concurrent threads
- **Elastic scaling**: created on demand, no thread pool needed
- **Automatic I/O offloading**: yields the CPU when blocked
- **Compatible with existing APIs**: supports `Thread`, `ExecutorService` and other standard APIs

**Configuration example:**
```yaml
# Enable Spring virtual threads
spring:
  threads:
    virtual:
      enabled: true

# Enable Tomcat virtual threads
server:
  tomcat:
    threads:
      virtual:
        enabled: true
    max-connections: 10000
```

**Async task executor:**
```java
@Configuration
@EnableAsync
public class AsyncConfig {
    @Bean(name = "taskExecutor")
    public Executor taskExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
```

**Performance comparison:**

| Metric | Platform Threads | Virtual Threads |
|------|------------------|-----------------|
| Thread creation cost | ~1MB stack | ~a few KB stack |
| Maximum concurrency | Thousands | Millions |
| Context switching | OS-level, expensive | User-mode, cheap |
| I/O blocking | Occupies an OS thread | Automatically offloaded, does not occupy |
| Best for | CPU-bound work | I/O-bound work |

**Notes:**
- Not suitable for CPU-bound computation (prefer parallel streams)
- `synchronized` blocks virtual threads (prefer `ReentrantLock`)
- `ThreadLocal` must be cleaned up explicitly (already implemented correctly)

**Detailed documentation:** [16 Virtual Threads Guide](./16-virtual-threads.md)
```
1. The client requests an upload URL
2. The server generates a presigned PUT URL
3. The client uploads directly to Silo
4. The upload completion callback reaches the server
5. The server saves file metadata to the database
```

### 2.13 Scheduled Jobs

| Technology | Version | Description |
|------|------|------|
| Quartz | 2.5.x | Job scheduling framework |
| Spring Scheduler | - | Lightweight task scheduling |

**Quartz configuration:**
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
      org.quartz.threadPool.threadCount: 10
```

**Cron expression examples:**

| Expression | Meaning |
|--------|------|
| 0 0 * * * ? | Every hour |
| 0 0 2 * * ? | Every day at 2 AM |
| 0 0 3 ? * SUN | Every Sunday at 3 AM |
| 0/30 * * * * ? | Every 30 seconds |
| 0 0 1 1 * ? | Every January 1 at 1 AM |

### 2.14 Documentation and API

| Technology | Version | Description |
|------|------|------|
| Springdoc OpenAPI | 3.0.2 | OpenAPI 3 documentation generation |
| Swagger UI | - | Interactive API documentation |

**Swagger configuration:**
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

**Access addresses:**
- Portal aggregated documentation (recommended): `https://localhost:5173/swagger-ui/index.html`, switch between the seven business modules at the top
- Module documentation: through the gateway at `/console/{service}/v3/api-docs`
- Direct `https://localhost:8080/swagger-ui.html` requires a client certificate

### 2.15 Messaging and Push

| Technology | Version | Description |
|------|------|------|
| Spring SseEmitter | 7.x | SSE support class provided by Spring Framework |
| Redis Pub/Sub | 8.x | Redis publish/subscribe (cluster support) |

**SSE (Server-Sent Events) features:**
- **One-way communication**: the server pushes messages to clients
- **HTTP-based**: uses standard HTTP for broad compatibility
- **Automatic reconnection**: the browser handles reconnection automatically
- **Text format**: supports text/event-stream
- **Lightweight**: simpler and easier than WebSocket

**Push modes:**
- **Unicast**: push to a specific user
- **Multicast**: push to a specific user group
- **Broadcast**: push to all online users

**Cluster support:**
- Single-node mode: a local SseEmitterManager manages connections
- Cluster mode: Redis Pub/Sub broadcasts messages across instances

**Detailed documentation:** [15 SSE Push Integration](./15-sse-push.md)

### 2.16 Utility Libraries

| Technology | Version | Description |
|------|------|------|
| MapStruct | 1.6.3 | Object mapping framework |
| Apache Commons Lang3 | 3.14.0 | String, date and other utilities |
| Apache Commons IO | 2.20.0 | IO utilities |
| Apache Commons Collections4 | 4.4 | Collection utilities |
| Apache Commons Codec | 1.16.1 | Encoding/decoding utilities |
| Guava | 33.4.0-jre | Google core libraries |
| FastExcel | 0.19.0 | Excel export |
| Oshi | 6.6.5 | System information collection |
| Picocli | 4.7.7 | Command parsing and subcommand dispatch for the developer CLI |
| Maven Shade Plugin | 3.6.1 | Packages the CLI into an executable fat jar (version managed by the Spring Boot BOM) |

**MapStruct object mapping:**

MapStruct is a high-performance object mapping framework that generates type-safe mapping code at
compile time.

**Core features:**
- **Compile-time code generation**: no runtime overhead, excellent performance
- **Type safety**: mapping configuration is checked at compile time
- **Zero dependencies**: generated code does not depend on the MapStruct runtime

**Dependency configuration:**
```xml
<!-- MapStruct -->
<dependency>
    <groupId>org.mapstruct</groupId>
    <artifactId>mapstruct</artifactId>
    <version>1.6.3</version>
</dependency>

<!-- MapStruct annotation processor -->
<dependency>
    <groupId>org.mapstruct</groupId>
    <artifactId>mapstruct-processor</artifactId>
    <version>1.6.3</version>
    <scope>provided</scope>
</dependency>
```

**Mapper interface location (system domain):**
```
iboot-system/src/main/java/com/iboot/system/application/mapper/
├── system/
│   ├── UserMapper.java      # User mapping
│   ├── DeptMapper.java      # Department mapping (tree support)
│   ├── RoleMapper.java      # Role mapping
│   ├── MenuMapper.java      # Menu mapping (tree support)
│   ├── PostMapper.java      # Post mapping
│   ├── DictMapper.java      # Dictionary mapping
│   └── ConfigMapper.java    # Configuration mapping
```

Job, message and file mappings live in `iboot-job`, `iboot-notify` and `iboot-file` respectively, not
in the system domain; see [docs/zh/23 §11.12](./23-microservice-foundation-guide.md) for table ownership
and read-only columns.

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

**Using a Mapper:**
```java
@RestController
@RequestMapping("/users")
public class UserController {
    private final UserMapper userMapper;

    // Constructor injection
    public UserController(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    public List<UserResponse> list() {
        List<User> users = userService.findAll();
        // MapStruct handles List iteration automatically
        return userMapper.toResponseList(users);
    }
}
```

**Generated code location:**
The generated implementation code is under `target/generated-sources/annotations/` after compilation.

**Notes:**
1. Mapping interfaces must be `interface`, not abstract classes
2. Fields with the same name are mapped automatically without `@Mapping`
3. For complex objects, use the `source` attribute to name the source field explicitly

### 2.16 Monitoring and Management

| Technology | Version | Description |
|------|------|------|
| Micrometer | - | Metrics library |
| Prometheus | - | Time-series database |
| Grafana | - | Visualization dashboards |
| Spring Boot Admin | 4.0.2 | Independent operations console (`iboot-ops`) |
| Logstash Logback Encoder | 8.0 | Structured logging |

**Actuator endpoints:**
```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus,beans,env
  endpoint:
    health:
      show-details: always
  metrics:
    export:
      prometheus:
        enabled: true
```

**Monitoring metrics:**
- **JVM metrics**: memory usage, GC count, thread count
- **System metrics**: CPU usage, file descriptors
- **HTTP metrics**: request volume, response time, error rate
- **Database metrics**: connection pool state, query time
- **Cache metrics**: hit rate, operation count
- **Business metrics**: login count, online users

### 2.17 AI Capabilities (Spring AI)

| Technology | Version | Description |
|------|------|------|
| Spring AI | 2.0.1 | Chat and Embedding abstractions available on Boot 4 |
| AgentScope Java | 2.0.1 | Agent orchestration (ReAct loop, tool calls, permission engine); starter built on Boot 4.0.3 |
| spring-ai-starter-model-openai | 2.0.1 | Connects to the Bailian OpenAI-compatible endpoint |
| Bailian DashScope | - | Chat and embedding services |
| qwen3.8-flash | - | Chat model, 1M context, thinking disabled by default |
| text-embedding-v4 | - | Embedding model, 1024 dimensions by default |
| Elasticsearch 9 | 9.5.5 | Knowledge-base `dense_vector` + BM25 hybrid retrieval |
| Neo4j | 5.26.33-community | Organization and RBAC knowledge graph (1.4 / 1.5, disabled by default) |
| PDFBox / Apache POI | 3.0.5 / 5.4.1 | Text PDF and DOCX parsing |
| qwen3.5-ocr | - | Scanned-document OCR, pluggable and disabled by default |
| MySQL shared `iboot` database / Silo | - | Knowledge-base metadata and original file storage |
| Micrometer | - | Token, first-token latency and error-rate metrics |

**Integration constraints:**

- Agent tools are registered only through `AgentTool` + `registerAgentTool`; the `@Tool` annotation and structured-output overloads are disabled to avoid the binary conflict between Spring AI (victools 5.0.0) and AgentScope (victools 4.38.0). Evidence is in `docs/zh/spike/ai-1.3-spike-report.md`.

- `base-url` must include `/v1`; the starter appends `/chat/completions` itself;
- A global `spring.ai.openai.api-key` is required; otherwise audio/image auto-configuration fails at startup;
- `enable_thinking=false` by default; when enabled, first-token p95 is 3.0–4.4 s, and 0.74–0.98 s when disabled;
- Embedding accepts at most 10 inputs per request.

**Service shape:** an independent `iboot-ai` service (8081) with shared Redis sessions; the resource
server verifies signatures with the JWK public key from `iboot-auth`. Knowledge-base retrieval uses BM25
+ kNN, both paths applying the same permission filter, and the application layer fuses them by
`1/(60+rank)` (the ES basic license does not include native RRF). Detailed configuration is in
[22 AI Workbench Guide](./22-ai-workbench-guide.md).

## Database and Middleware

### 2.14 Relational Database

| Technology | Version | Description |
|------|------|------|
| MySQL | 8.4 (image 8.4.13) | Relational database management system |

**MySQL 8.4 features:**
- Transaction support (ACID)
- Index optimization
- Views, stored procedures and triggers
- JSON data type support
- Window functions

### 2.15 Cache Database

| Technology | Version | Description |
|------|------|------|
| Redis | 8.x | In-memory data store |

**Redis data structures:**
- String: strings (caching, counters)
- Hash: hashes (object storage)
- List: lists (queues)
- Set: sets (deduplication)
- ZSet: sorted sets (leaderboards)
- Pub/Sub: publish/subscribe (notifications)

### 2.16 Search Engine

| Technology | Description |
|------|------|
| Elasticsearch | Distributed search and analytics engine |

**Elasticsearch use cases:**
- Log storage and analysis
- Full-text search
- Data aggregation and analysis

### 2.16.1 Graph Database (Neo4j)

| Technology | Version | Description |
|------|------|------|
| Neo4j | 5.26.33-community | Organization and RBAC relationship graph (1.4 / 1.5) |
| neo4j-java-driver | 6.0.2 | Managed by Boot 4.0.3; officially compatible with 4.4 / 5.x / 2025.x servers |

The knowledge graph is disabled by default and enabled on demand only after starting the graph
database with `docker compose --profile graph up -d neo4j`; no connection is created when disabled.

## Operations and Deployment

### 2.17 Containerization

| Technology | Description |
|------|------|
| Docker | Container platform |
| Docker Compose | Multi-container orchestration tool |

**Docker advantages:**
- Environment consistency (development/testing/production)
- Fast deployment and scaling
- Resource isolation
- Version control

### 2.18 Continuous Integration

| Technology | Description |
|------|------|
| Maven | Java project build tool |
| npm/yarn | Frontend dependency management |

## Monitoring and Observability

### 2.19 Metrics Monitoring

| Technology | Description |
|------|------|
| Micrometer | Metrics facade |
| Prometheus | Time-series database and monitoring system |
| Grafana | Visualization dashboards |

**Monitoring metric system:**
- **JVM metrics**: memory usage, GC count, thread count
- **System metrics**: CPU usage, disk usage
- **HTTP metrics**: request volume, response time, error rate
- **Business metrics**: login count, online users, cache hit rate
- **Database metrics**: connection pool state, slow queries

### 2.20 Logging

| Technology | Description |
|------|------|
| ELK Stack | Elasticsearch + Logstash + Kibana |
| Logback | Java logging framework |

**Log collection flow:**
1. Applications write structured logs to Kafka through the shared `KafkaAppender` (`iboot-logs`, retained for 24 hours)
2. Logstash consumes Kafka, parses the logs and writes them to Elasticsearch
3. Logs are stored in Elasticsearch
4. Kibana provides search and visualization

Kafka buffers logs only and does not share a broker with business events; see
[docs/zh/11 §11.11.1](./11-observability.md) for pipeline details.

### 2.21 Distributed Tracing

| Technology | Description |
|------|------|
| Spring Boot OpenTelemetry | Application-side instrumentation and OTLP reporting (managed by Boot 4.0.3) |
| Grafana Tempo | Distributed tracing backend, a native Grafana data source |
| Grafana | Trace query and visualization |

**Tracing flow:**
1. Applications produce spans through `spring-boot-starter-opentelemetry`
2. Spans are reported to Tempo over OTLP/HTTP (default `https://localhost:4318/v1/traces`)
3. The portal's "Tempo Tracing" entry embeds Grafana Explore in kiosk mode with the Tempo data source preselected; you can also query traces directly in Grafana with Tempo as the data source and correlate them with ELK logs by TraceID

SkyWalking is not part of the main path; it was introduced as an **auxiliary comparison experiment**
during the phase-2 wrap-up (agent auto-instrumentation vs. the existing SDK instrumentation). The
experiment is complete, and the conclusion is to keep Tempo and not promote SkyWalking. Component
versions, startup, dual-backend acceptance and overhead measurement are in [docs/zh/24](<./24-skywalking-tempo-comparison.md>);
the selection background is in [ROADMAP §12.7](../../ROADMAP.md) (Chinese).

### 2.21.1 Service Governance (Sentinel)

| Technology | Version | Description |
|------|------|------|
| Sentinel Core / Adapter | 1.8.9 | Ships with SCA 2025.1.0.0; gateway route rate limiting, cross-service circuit breaking and degradation, entry flow control |
| Sentinel Gateway Adapter | 1.8.9 | SCA `spring-cloud-alibaba-sentinel-gateway`; uses the route ID as the resource |
| Sentinel Dashboard | 1.8.10 | Independent governance console on port 8858; HTTPS + login, required locally |
| Nacos Config | 3.1.1 (client) / 3.3.0 (server) | Authoritative rule source, `SENTINEL_GROUP` / JSON data-id |
| `iboot-sentinel` | — | Non-deployable module: `MetricExtension` → Micrometer, exposing `sentinel_*` metrics |

Rule data-ids, Dashboard access boundaries, failure drills and rollback are in
[23 Microservice Foundation Guide §13](./23-microservice-foundation-guide.md); governance metrics are in
[11 Observability §11.7.2](./11-observability.md).

### 2.21.2 Distributed Transactions (Seata)

| Technology | Version | Description |
|------|------|------|
| Seata Client | 2.5.0 (`org.apache.seata`) | Ships with SCA 2025.1.0.0; AT and TCC, `seata-spring-boot-starter` |
| Seata Server | 2.6.0 | `apache/seata-server`, TC 8091, file store + named volume |
| Participants | — | `iboot-workflow` (TM + RM), `iboot-system` (RM) |
| `undo_log` | — | One shared table in the single database, created by the V5 migration in `iboot-db-init` |
| TCC data source | — | `TccDruidDataSource` in `iboot-system`, excluding the AT auto proxy by class name |
| Transfer record | — | `sys_leave_quota_transfer`, created by the V6 migration, carrying the TCC state machine |

Atomicity of approval and quota deduction, XID propagation, failure semantics, AT/TCC coexistence
limits and acceptance scripts are in [23 Microservice Foundation Guide §16/§17](./23-microservice-foundation-guide.md);
spike conclusions are in [Seata 2.5.0 Compatibility Spike Report](./spike/seata-2.5-spike-report.md)
and [Seata TCC Spike Report](./spike/seata-tcc-spike-report.md).

### 2.21.3 Identity and Authorization Plane (B5)

| Technology | Version | Description |
|------|------|------|
| mTLS service certificates | — | One leaf certificate per service, shared by server and client, with both `serverAuth` / `clientAuth` EKUs |
| SPIFFE ID | — | Certificate URI SAN `spiffe://iboot.local/service/<name>`; falls back to CN when no SPIFFE ID is present |
| OPA | 1.8.0 | `openpolicyagent/opa`, `8181` on the `app` network; centralized service-to-service authorization, falling back to local rules when empty |
| SPIRE Server / Agent | 1.12.4 | `ghcr.io/spiffe/spire-*`, `spire` profile; Workload API issues X.509-SVIDs; enabled by default in `dev-init.sh` / `docker-deploy.sh`, `IBOOT_SVID_ENABLED=false` falls back to mkcert |

Certificate generation, rotation, residual boundaries and acceptance commands are maintained only in
[27 TLS and Zero Trust Guide](<./27-tls-zero-trust-guide.md>); OPA policies and SPIRE demo steps are in
[23 Microservice Foundation Guide §19](./23-microservice-foundation-guide.md).

## Technology Rationale

### 2.22 Frontend Rationale

| Technology | Rationale | Alternatives |
|------|----------|----------|
| Vue 3 | Gentle learning curve, mature ecosystem, flexible Composition API | React, Angular |
| TypeScript | Type safety, good IDE support, fewer runtime errors | JavaScript |
| Pinia | Simpler than Vuex, TypeScript-friendly | Vuex, Zustand |
| Element Plus | Rich components, complete documentation, ready to use | Ant Design Vue, Naive UI |
| Vite | Fast startup, fast HMR, simple configuration | Webpack, Rollup |

### 2.23 Backend Rationale

| Technology | Rationale | Alternatives |
|------|----------|----------|
| Spring Boot | Mature ecosystem, high productivity, enterprise support, auto-configuration | Quarkus, Micronaut, Helidon |
| Spring Security | Powerful, extensible, active community, seamless Spring integration | Apache Shiro, Keycloak |
| MyBatis + PageHelper | Flexible, controllable SQL, complex queries, mature pagination, low learning cost | JPA/Hibernate, jOOQ |
| Redis | High performance, multiple data structures, persistence, Pub/Sub, cluster support | Memcached, Ehcache |
| JWT | Stateless authentication, suitable for microservices, cross-platform, custom claims | Session/Cookie, OAuth2 |
| Druid | From Alibaba, powerful monitoring, excellent performance, WallFilter against SQL injection | HikariCP, Tomcat JDBC |
| Flyway | Database version management, rollback support, good Spring integration, SQL-based migrations | Liquibase |
| Quartz | Powerful, cluster support, persistence, flexible Cron expressions | Spring Scheduler, XXL-JOB |
| Silo | Open source and free (MinIO-compatible fork), S3-compatible, high performance, simple deployment, cloud-native friendly | FastDFS, Ceph, AWS S3 |
| Elasticsearch | Distributed search, real-time analytics, ELK logging, powerful aggregation | Solr, Meilisearch, OpenSearch |
| MapStruct | Compile-time code generation, high performance, type safety | ModelMapper, Dozer, Orika |
| SSE | HTTP-based one-way push, native browser support, lightweight, automatic reconnection | WebSocket, long polling |

**Why Spring Boot:**
- **Convention over configuration**: extensive auto-configuration reduces XML and boilerplate
- **Embedded container**: run the JAR directly, no WAR deployment
- **Production-ready**: Actuator provides health checks and metrics
- **Microservice-friendly**: seamless Spring Cloud integration
- **Rich ecosystem**: almost every Java library has a Spring Boot Starter

**MyBatis vs JPA:**
| Comparison | MyBatis | JPA/Hibernate |
|--------|---------|---------------|
| SQL control | Full control, hand-written SQL | Generated, HQL / Criteria |
| Learning curve | Low; knowing SQL is enough | Higher; must understand ORM concepts |
| Complex queries | Flexible, supports complex SQL | More complex; JPQL has limits |
| Performance tuning | Easy to optimize | Requires understanding N+1 and similar issues |
| Best for | Complex business logic with high SQL-tuning needs | Simple CRUD with a clear domain model |

**Druid vs HikariCP:**
| Comparison | Druid | HikariCP |
|--------|-------|----------|
| Performance | Excellent | Extremely fast (Spring Boot default) |
| Monitoring | Strong built-in monitoring | Simple |
| Firewall | WallFilter against SQL injection | None |
| Extensibility | Rich plugins | Minimal |
| Recommendation | When monitoring and SQL analysis are needed | When pursuing maximum performance |

**SSE vs WebSocket:**

| Comparison | SSE | WebSocket |
|--------|-----|-----------|
| Direction | One-way (server→client) | Bidirectional |
| Protocol | HTTP | WebSocket (ws://) |
| Browser support | Native (EventSource) | Native (WebSocket) |
| Connection setup | Simple (HTTP GET) | Requires a handshake |
| Message format | text/event-stream | Binary/text |
| Reconnection | Handled automatically by the browser | Must be implemented manually |
| Server complexity | Low | Higher |
| Best for | Push notifications, alerts, real-time updates | Chat rooms, online games, collaborative editing |
| Recommendation | Prefer SSE for one-way push | Choose WebSocket for bidirectional interaction |

SSE is the ideal choice for message push, especially for notifications and message reminders in an
admin system. Compared with WebSocket, SSE has these advantages:
- **Simple development**: the server uses SseEmitter and the client uses the EventSource API
- **Simple protocol**: based on standard HTTP, no extra protocol support
- **Automatic reconnection**: the browser handles reconnection, no manual implementation
- **Lightweight**: a simple message format with less overhead
- **Firewall-friendly**: uses standard HTTP ports and is rarely blocked

For the detailed implementation and usage guide, see [15 SSE Push Integration](./15-sse-push.md).

### 2.24 Database Rationale

| Technology | Rationale | Alternatives |
|------|----------|----------|
| MySQL | Mature, stable, mature ecosystem, rich documentation | PostgreSQL, MariaDB |
| Redis | In-memory, high performance, Pub/Sub support | Memcached |
| Elasticsearch | Distributed, real-time search, aggregation analytics | Solr, Meilisearch |

## Version Compatibility

### 2.25 Frontend Dependency Versions

```json
{
  "vue": "^3.4.0",
  "vue-router": "^4.2.0",
  "pinia": "^2.1.0",
  "element-plus": "^2.4.0",
  "axios": "^1.6.0",
  "typescript": "~5.4.0",
  "vite": "^5.0.0"
}
```

### 2.26 Backend Dependency Versions

**Complete Maven dependency configuration:**

```xml
<project>
    <modelVersion>4.0.0</modelVersion>
    <groupId>com.iboot</groupId>
    <artifactId>iboot-system</artifactId>
    <version>1.0.0</version>

    <properties>
        <!-- Java Version -->
        <java.version>25</java.version>
        <maven.compiler.source>25</maven.compiler.source>
        <maven.compiler.target>25</maven.compiler.target>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>

        <!-- Spring Boot Dependencies -->
        <spring-boot.version>4.0.3</spring-boot.version>

        <!-- Persistence -->
        <mybatis-spring-boot.version>4.0.1</mybatis-spring-boot.version>
        <mysql-connector.version>9.1.0</mysql-connector.version>
        <pagehelper.version>2.1.1</pagehelper.version>

        <!-- JWT -->
        <jjwt.version>0.13.0</jjwt.version>

        <!-- Apache Commons -->
        <commons-lang3.version>3.14.0</commons-lang3.version>
        <commons-io.version>2.20.0</commons-io.version>
        <commons-collections4.version>4.4</commons-collections4.version>
        <commons-codec.version>1.16.1</commons-codec.version>

        <!-- Google Guava -->
        <guava.version>33.4.0-jre</guava.version>

        <!-- API Documentation -->
        <springdoc.version>3.0.2</springdoc.version>

        <!-- Database Migration -->
        <flyway.version>11.14.1</flyway.version>

        <!-- Database Connection Pool -->
        <druid.version>1.2.28</druid.version>

        <!-- Spring Boot Admin -->
        <spring-boot-admin.version>4.0.2</spring-boot-admin.version>

        <!-- Oshi (System Info) -->
        <oshi.version>6.6.5</oshi.version>

        <!-- MinIO Object Storage -->
        <minio.version>8.5.7</minio.version>

        <!-- FastExcel -->
        <fastexcel.version>0.19.0</fastexcel.version>

        <!-- Caffeine Cache -->
        <caffeine.version>3.1.8</caffeine.version>

        <!-- Elasticsearch Java Client -->
        <elasticsearch-java.version>9.2.5</elasticsearch-java.version>

        <!-- Logstash Logback Encoder -->
        <logstash-logback-encoder.version>9.0</logstash-logback-encoder.version>

        <!-- MapStruct -->
        <mapstruct.version>1.6.3</mapstruct.version>
    </properties>
</project>
```

**Core dependency list:**

| Dependency | GroupId | ArtifactId | Version |
|------|---------|------------|------|
| Spring Boot | org.springframework.boot | spring-boot-starter-parent | 4.0.3 |
| Spring Cloud | org.springframework.cloud | spring-cloud-dependencies | 2025.1.0 |
| Spring Cloud Alibaba | com.alibaba.cloud | spring-cloud-alibaba-dependencies | 2025.1.0.0 |
| Nacos | com.alibaba.nacos | nacos-client | 3.1.1 (server 3.3.0) |
| Sentinel | com.alibaba.csp | sentinel-core | 1.8.9 (Dashboard 1.8.10) |
| Seata | org.apache.seata | seata-spring-boot-starter | 2.5.0 (TC 2.6.0) |
| RocketMQ | org.apache.rocketmq | rocketmq-client-java | 5.2.2 (server 5.5.0) |
| Kafka | org.springframework.kafka | spring-kafka | 4.0.3 (server 4.4.0) |
| MyBatis | org.mybatis.spring.boot | mybatis-spring-boot-starter | 4.0.1 |
| PageHelper | com.github.pagehelper | pagehelper-spring-boot-starter | 2.1.1 |
| MySQL Driver | com.mysql | mysql-connector-j | 9.1.0 |
| Druid | com.alibaba | druid-spring-boot-4-starter | 1.2.28 |
| Flyway | org.springframework.boot | spring-boot-starter-flyway | 4.0.3 (manages Flyway 11.14.1) |
| JWT | io.jsonwebtoken | jjwt-api/impl/jackson | 0.13.0 |
| Springdoc | org.springdoc | springdoc-openapi-starter-webmvc-ui | 3.0.2 |
| MapStruct | org.mapstruct | mapstruct | 1.6.3 |
| MapStruct Processor | org.mapstruct | mapstruct-processor | 1.6.3 |
| Caffeine | com.github.ben-manes.caffeine | caffeine | 3.1.8 |
| MinIO | io.minio | minio | 8.5.7 |
| Elasticsearch | co.elastic.clients | elasticsearch-java | 9.2.5 (managed by Boot) |
| PDFBox | org.apache.pdfbox | pdfbox | 3.0.5 |
| Apache POI | org.apache.poi | poi-ooxml | 5.4.1 |
| Guava | com.google.guava | guava | 33.4.0-jre |
| Apache Commons Lang3 | org.apache.commons | commons-lang3 | 3.14.0 |
| Apache Commons IO | commons-io | commons-io | 2.20.0 |
| Spring Boot Admin | de.codecentric | spring-boot-admin-starter-server | 4.0.2 |
| Micrometer Prometheus | io.micrometer | micrometer-registry-prometheus | - |

### 2.27 Upgrade Recommendations

1. **Patch upgrades**: update patch versions regularly to fix security vulnerabilities
2. **Minor upgrades**: evaluate new features and test compatibility
3. **Major upgrades**: watch for breaking changes and prepare a migration plan

## Related Documentation

### 2.28 Cache Architecture Details

- **[12 Two-Level Cache Design](./12-two-level-cache.md)** - Complete two-level cache design, including:
  - Cache architecture (read flow, write flow, invalidation flow)
  - Core components (TwoLevelCacheManager, TwoLevelCache, CacheEvictMessageListener)
  - Cache strategies and annotations
  - Distributed cache consistency (Redis Pub/Sub)
  - Cache monitoring and performance optimization
  - Common solutions (penetration, breakdown, avalanche)

### 2.29 Observability Details

- **[11 Observability](./11-observability.md)** - Complete monitoring, logging and alerting design, including:
  - Monitoring architecture (Prometheus + Thanos + Grafana)
  - Metrics (Micrometer + Actuator)
  - Logging (Logback + ELK Stack)
  - Alerting (Alertmanager)
  - Grafana dashboards
  - Thanos long-term storage

### 2.30 SSE Push Details

- **[15 SSE Push Integration](./15-sse-push.md)** - Complete SSE push documentation, including:
  - SSE overview and rationale
  - Push architecture (unicast, multicast, broadcast)
  - Core components (SseEmitterManager, PushEventService, RedisPushEventBroadcaster)
  - Push event types and the CloudEvents specification
  - Frontend SSE client wrapper and Vue Composable usage
  - Message push triggers (in-app messages, read notifications)
  - Monitoring metrics and Grafana dashboard configuration
  - API documentation and usage examples
  - Best practices and common solutions

### 2.31 Architecture, Security and Roadmap

- **[03 Architecture](./03-architecture.md)** — module topology, DDD layers, data flow, permissions and caching
- **[23 Microservice Foundation Guide](./23-microservice-foundation-guide.md)** — Nacos, gateway, tracing, Sentinel, Seata and least privilege
- **[27 TLS and Zero Trust Guide](<./27-tls-zero-trust-guide.md>)** — certificates, SVID, OPA, rotation and troubleshooting
- **[ROADMAP](../../ROADMAP.md)** — the five Native lines, version matrix, risks and decision records (Chinese)
