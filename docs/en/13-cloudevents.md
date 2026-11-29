# 13 CloudEvents Integration

> Language: [English](./13-cloudevents.md) · [中文](../zh/13-CloudEvents 集成.md)

## Table of Contents

1. [CloudEvents Overview](#cloudevents-overview)
2. [Integration Architecture](#integration-architecture)
3. [Backend Implementation](#backend-implementation)
4. [Frontend Adaptation](#frontend-adaptation)
5. [Endpoint Coverage](#endpoint-coverage)
6. [Response Format Examples](#response-format-examples)
7. [Configuration and Usage](#configuration-and-usage)
8. [Best Practices](#best-practices)

## CloudEvents Overview

### What Is CloudEvents

[CloudEvents](https://cloudevents.io/) is a CNCF (Cloud Native Computing Foundation) incubating
project that defines a common, standardized format for event data. It provides a uniform way to
describe events so they can move easily between systems, platforms and services.

### Why CloudEvents

iBoot introduced CloudEvents for these reasons:

1. **Standardization**: CloudEvents is an industry-recognized event specification, widely adopted by Kubernetes, Knative, OpenShift and other mainstream platforms
2. **Observability**: a uniform event format simplifies log collection, tracing and monitoring
3. **Decoupling**: producers and consumers only need to follow one format, reducing coupling
4. **Extensibility**: metadata extensions support future evolution
5. **Interoperability**: easy integration with external event-driven architectures (such as Knative Eventing and Apache EventMesh)

### CloudEvents 1.0 Core Attributes

| Attribute | Type | Required | Description |
|------|------|------|------|
| `specversion` | String | Yes | CloudEvents specification version, fixed at "1.0" |
| `id` | String | Yes | Unique event identifier |
| `type` | String | Yes | Event type in reverse-DNS notation |
| `source` | URI | Yes | Event source identifier |
| `time` | Timestamp | Yes | Event time |
| `datacontenttype` | String | Yes | Data content type (MIME type) |
| `data` | Any | No | Event payload |

## Integration Architecture

### Overall Architecture

iBoot integrates CloudEvents in **Structured Mode**, wrapping the existing unified response format
`Result<T>` as the CloudEvents `data` content.

```
┌─────────────────────────────────────────────────────────────┐
│                      Client Request                          │
└─────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────┐
│                   Spring MVC Controller                      │
│  @RestController                                             │
│  - UserController                                            │
│  - ... (per-service /api/** controllers)                     │
└─────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────┐
│              ResponseBodyAdvice (interceptor)                │
│  CloudEventResponseBodyAdvice                                │
│  - Intercepts /api/** paths                                  │
│  - Checks whether the return type is Result<T>               │
│  - Wraps it into CloudEventBody                              │
└─────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────┐
│                   CloudEventBody                             │
│  {                                                           │
│    "specversion": "1.0",                                     │
│    "id": "ce-uuid",                                          │
│    "type": "com.iboot.response.success",                     │
│    "source": "/api/user",                                    │
│    "time": "2026-03-11T10:30:00+08:00",                      │
│    "datacontenttype": "application/json",                    │
│    "data": Result<T>                                         │
│  }                                                           │
└─────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────┐
│                   Jackson Serializer                         │
│  - application/cloudevents+json Content-Type                 │
└─────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────┐
│                      Client Response                         │
│  Axios Response Interceptor unwraps CloudEvents              │
└─────────────────────────────────────────────────────────────┘
```

### Technology Comparison

| Approach | Mode | Advantages | Disadvantages |
|------|------|------|------|
| **Structured mode** | CloudEvents as the full JSON body | Complete format, easy to debug, frontend-friendly | Slightly larger responses |
| Binary mode | CloudEvents attributes in HTTP headers | Smallest body | Header size limits, harder to debug |

**Decision**: use **structured mode**, with CloudEvents as the outer wrapper and the existing
`Result<T>` as `data`.

### Data Flow Design

```
User action → Controller → ApplicationService → DomainModel
                                                   │
                                                   ▼
                                              Repository
                                                   │
                                                   ▼
┌──────────────────────────────────────────────────┘
│
▼
Controller returns Result<T>
│
▼
CloudEventResponseBodyAdvice intercepts
│
▼
Determine the event type (CloudEventTypes)
│
▼
Determine the event source (from the request URI)
│
▼
Generate the event ID (UUID)
│
▼
Wrap into CloudEventBody
│
▼
Jackson serializes to JSON
│
▼
Return to the client
```

## Backend Implementation

### Project Structure

```
Each business service maintains its own copy (iboot-file as an example):

iboot-file/src/main/java/com/iboot/file/
├── common/
│   └── cloudevent/
│       ├── CloudEventTypes.java          # Response types and reserved business event constants
│       ├── CloudEventFactory.java        # Event factory
│       └── CloudEventBody.java           # Response body wrapper
└── interfaces/
    ├── advisor/
    │   └── CloudEventResponseBodyAdvice.java  # Response interceptor
    └── config/
        └── CloudEventConfig.java         # Message converter configuration

Result / PageResult / I18nUtil live in com.iboot.kernel.web in iboot-kernel; services do not copy them.
```

### Core Components

#### 1. CloudEventTypes - Event Type Constants

Defines common response types and reserved business event constants:

```java
public final class CloudEventTypes {

    private CloudEventTypes() {
        // Prevent instantiation
    }

    // ==================== Common response events ====================
    public static final String RESPONSE_SUCCESS = "com.iboot.response.success";
    public static final String RESPONSE_ERROR = "com.iboot.response.error";

    // ==================== Authentication events ====================
    public static final String AUTH_LOGIN_SUCCESS = "com.iboot.auth.login.success";
    public static final String AUTH_LOGIN_FAILED = "com.iboot.auth.login.failed";
    public static final String AUTH_LOGOUT_SUCCESS = "com.iboot.auth.logout.success";
    public static final String AUTH_REGISTER_SUCCESS = "com.iboot.auth.register.success";

    // ==================== User management events ====================
    public static final String USER_CREATED = "com.iboot.user.created";
    public static final String USER_UPDATED = "com.iboot.user.updated";
    public static final String USER_DELETED = "com.iboot.user.deleted";
    public static final String USER_PASSWORD_RESET = "com.iboot.user.password.reset";
    public static final String USER_STATUS_CHANGED = "com.iboot.user.status.changed";

    // ==================== Role management events ====================
    public static final String ROLE_CREATED = "com.iboot.role.created";
    public static final String ROLE_UPDATED = "com.iboot.role.updated";
    public static final String ROLE_DELETED = "com.iboot.role.deleted";
    public static final String ROLE_PERMISSION_ASSIGNED = "com.iboot.role.permission.assigned";

    // ==================== Department management events ====================
    public static final String DEPT_CREATED = "com.iboot.dept.created";
    public static final String DEPT_UPDATED = "com.iboot.dept.updated";
    public static final String DEPT_DELETED = "com.iboot.dept.deleted";

    // ==================== Post management events ====================
    public static final String POST_CREATED = "com.iboot.post.created";
    public static final String POST_UPDATED = "com.iboot.post.updated";
    public static final String POST_DELETED = "com.iboot.post.deleted";

    // ==================== Menu management events ====================
    public static final String MENU_CREATED = "com.iboot.menu.created";
    public static final String MENU_UPDATED = "com.iboot.menu.updated";
    public static final String MENU_DELETED = "com.iboot.menu.deleted";

    // ==================== Dictionary management events ====================
    public static final String DICT_TYPE_CREATED = "com.iboot.dict.type.created";
    public static final String DICT_TYPE_UPDATED = "com.iboot.dict.type.updated";
    public static final String DICT_TYPE_DELETED = "com.iboot.dict.type.deleted";
    public static final String DICT_DATA_CREATED = "com.iboot.dict.data.created";
    public static final String DICT_DATA_UPDATED = "com.iboot.dict.data.updated";
    public static final String DICT_DATA_DELETED = "com.iboot.dict.data.deleted";

    // ==================== Parameter configuration events ====================
    public static final String CONFIG_CREATED = "com.iboot.config.created";
    public static final String CONFIG_UPDATED = "com.iboot.config.updated";
    public static final String CONFIG_DELETED = "com.iboot.config.deleted";

    // ==================== Announcement events ====================
    public static final String NOTICE_CREATED = "com.iboot.notice.created";
    public static final String NOTICE_UPDATED = "com.iboot.notice.updated";
    public static final String NOTICE_DELETED = "com.iboot.notice.deleted";

    // ==================== Message center events ====================
    public static final String MESSAGE_SENT = "com.iboot.message.sent";
    public static final String MESSAGE_MARKED_READ = "com.iboot.message.marked.read";
    public static final String MESSAGE_DELETED = "com.iboot.message.deleted";
    public static final String MESSAGE_TEMPLATE_CREATED = "com.iboot.message.template.created";
    public static final String MESSAGE_TEMPLATE_UPDATED = "com.iboot.message.template.updated";
    public static final String MESSAGE_TEMPLATE_DELETED = "com.iboot.message.template.deleted";

    // ==================== Scheduled job events ====================
    public static final String JOB_CREATED = "com.iboot.job.created";
    public static final String JOB_UPDATED = "com.iboot.job.updated";
    public static final String JOB_DELETED = "com.iboot.job.deleted";
    public static final String JOB_STARTED = "com.iboot.job.started";
    public static final String JOB_STOPPED = "com.iboot.job.stopped";
    public static final String JOB_PAUSED = "com.iboot.job.paused";
    public static final String JOB_RESUMED = "com.iboot.job.resumed";

    // ==================== File management events ====================
    public static final String FILE_UPLOADED = "com.iboot.file.uploaded";
    public static final String FILE_DELETED = "com.iboot.file.deleted";

    // ==================== Log management events ====================
    public static final String LOG_OPERATION_CREATED = "com.iboot.log.operation.created";
    public static final String LOG_LOGIN_CREATED = "com.iboot.log.login.created";

    // ==================== System monitoring events ====================
    public static final String MONITOR_SERVER_INFO = "com.iboot.monitor.server.info";
    public static final String MONITOR_REDIS_INFO = "com.iboot.monitor.redis.info";
    public static final String MONITOR_SILO_INFO = "com.iboot.monitor.silo.info";
    public static final String STATISTICS_INFO = "com.iboot.statistics.info";
    public static final String DASHBOARD_INFO = "com.iboot.dashboard.info";
}
```

**Event categories**:
`CloudEventTypes` defines common response events and reserved business event constants; the current
response wrapper actually emits only:

- `RESPONSE_SUCCESS` (`com.iboot.response.success`)
- `RESPONSE_ERROR` (`com.iboot.response.error`)

Business event constants are reserved for explicit future publication and are not produced
automatically by the common response wrapper.

#### 2. CloudEventBody - Response Wrapper

```java
@Data
@Accessors(chain = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudEventBody<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * CloudEvents specification version
     */
    @JsonProperty("specversion")
    private String specversion = "1.0";

    /**
     * Event ID, unique
     */
    @JsonProperty("id")
    private String id;

    /**
     * Event type
     */
    @JsonProperty("type")
    private String type;

    /**
     * Event source
     */
    @JsonProperty("source")
    private String source;

    /**
     * Event time
     */
    @JsonProperty("time")
    private String time;

    /**
     * Data content type
     */
    @JsonProperty("datacontenttype")
    private String datacontenttype = "application/json";

    /**
     * The actual business data (the original Result response)
     */
    @JsonProperty("data")
    private Result<T> data;

    /**
     * Create a CloudEventBody for a success response
     */
    public static <T> CloudEventBody<T> success(String source, T data) {
        CloudEventBody<T> body = new CloudEventBody<>();
        body.setId(generateId());
        body.setType(CloudEventTypes.RESPONSE_SUCCESS);
        body.setSource(source);
        body.setTime(OffsetDateTime.now(ZoneId.systemDefault()).toString());
        body.setData(Result.success(data));
        return body;
    }

    /**
     * Create a CloudEventBody for an error response
     */
    public static <T> CloudEventBody<T> error(String source, String message) {
        CloudEventBody<T> body = new CloudEventBody<>();
        body.setId(generateId());
        body.setType(CloudEventTypes.RESPONSE_ERROR);
        body.setSource(source);
        body.setTime(OffsetDateTime.now(ZoneId.systemDefault()).toString());
        body.setData(Result.error(message));
        return body;
    }

    /**
     * Build a CloudEventBody from a Result
     */
    public static <T> CloudEventBody<T> fromResult(Result<T> result, String source) {
        CloudEventBody<T> body = new CloudEventBody<>();
        body.setId(generateId());
        body.setType(determineEventType(result));
        body.setSource(source);
        body.setTime(OffsetDateTime.now(ZoneId.systemDefault()).toString());
        body.setData(result);
        return body;
    }

    private static String determineEventType(Result<?> result) {
        if (result != null && result.getCode() != null && result.getCode() == 200) {
            return CloudEventTypes.RESPONSE_SUCCESS;
        }
        return CloudEventTypes.RESPONSE_ERROR;
    }

    private static String generateId() {
        return "ce-" + UUID.randomUUID();
    }
}
```

**Key characteristics**:
- `@JsonProperty` ensures field names follow the CloudEvents specification (lowercase hyphenated)
- `@JsonInclude(JsonInclude.Include.NON_NULL)` omits null values
- Implements `Serializable` for serialization support
- Static factory methods simplify usage

#### 3. CloudEventResponseBodyAdvice - Response Interceptor

Automatically intercepts and wraps responses:

```java
@Slf4j
@RestControllerAdvice(basePackages = "com.iboot.file.interfaces")
public class CloudEventResponseBodyAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType,
                           Class<? extends HttpMessageConverter<?>> converterType) {
        // Intercept methods returning Result<T> (excluding CloudEventBody)
        return Result.class.isAssignableFrom(returnType.getParameterType())
                && !CloudEventBody.class.isAssignableFrom(returnType.getParameterType());
    }

    @Override
    public Object beforeBodyWrite(Object body,
                                  MethodParameter returnType,
                                  MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request,
                                  ServerHttpResponse response) {
        // Return directly when body is null
        if (body == null) {
            return null;
        }

        // Do not wrap again when it is already a CloudEventBody
        if (body instanceof CloudEventBody) {
            return body;
        }

        // Use the request URI as the event source
        HttpServletRequest servletRequest =
            ((ServletServerHttpRequest) request).getServletRequest();
        String requestURI = servletRequest.getRequestURI();

        // Intercept only /api/** requests
        if (!requestURI.startsWith("/api/")) {
            return body;
        }

        // Wrap Result bodies into CloudEventBody
        if (body instanceof Result) {
            Result<?> result = (Result<?>) body;

            // Determine the event type
            String eventType = determineEventType(result);

            // Use the request URI as the event source
            return CloudEventBody.fromResult(result, eventType, requestURI);
        }

        // Return other types directly (no wrapping)
        return body;
    }

    /**
     * Determine the event type from the response result
     */
    private String determineEventType(Result<?> result) {
        if (result != null && Objects.equals(result.getCode(), 200)) {
            return CloudEventTypes.RESPONSE_SUCCESS;
        }
        return CloudEventTypes.RESPONSE_ERROR;
    }
}
```

**Interception rules**:
- Package path: each service's controller package (for example `com.iboot.file.interfaces`)
- Return type: `Result<T>` (excluding `CloudEventBody`)
- Request path: `/api/**`
- Event source: the request URI (for example `/api/user/1`)
- Event type: determined automatically from the response status code (200 means success, otherwise error)

#### 4. CloudEventConfig - Message Converter Configuration

Configures the Jackson serializer and Content-Type:

```java
@Configuration
public class CloudEventConfig {

    @Bean
    public JacksonJsonHttpMessageConverter cloudEventHttpMessageConverter() {
        JacksonJsonHttpMessageConverter converter = new JacksonJsonHttpMessageConverter();
        List<MediaType> supportedMediaTypes = new ArrayList<>();
        // Set only the CloudEvents-specific Content-Type to avoid affecting other JSON responses (such as springdoc)
        supportedMediaTypes.add(MediaType.valueOf("application/cloudevents+json"));
        converter.setSupportedMediaTypes(supportedMediaTypes);
        return converter;
    }
}
```

### Maven Dependencies

```xml
<!-- CloudEvents core library -->
<dependency>
    <groupId>io.cloudevents</groupId>
    <artifactId>cloudevents-core</artifactId>
    <version>4.0.1</version>
</dependency>

<!-- CloudEvents JSON serialization (Jackson) -->
<dependency>
    <groupId>io.cloudevents</groupId>
    <artifactId>cloudevents-json-jackson</artifactId>
    <version>4.0.1</version>
</dependency>

<!-- CloudEvents HTTP binding -->
<dependency>
    <groupId>io.cloudevents</groupId>
    <artifactId>cloudevents-http-basic</artifactId>
    <version>4.0.1</version>
</dependency>
```

## Frontend Adaptation

### TypeScript Type Definitions

Add the CloudEvents types to `iboot-portal/src/api/auth.ts`:

```typescript
/**
 * CloudEvents 1.0 response format
 * https://github.com/cloudevents/spec
 */
export interface CloudEvent<T> {
  /**
   * CloudEvents specification version
   */
  specversion: string
  /**
   * Event ID, unique
   */
  id: string
  /**
   * Event type, for example com.iboot.user.created
   */
  type: string
  /**
   * Event source, usually the request path
   */
  source: string
  /**
   * Event time, ISO 8601 format
   */
  time: string
  /**
   * Data content type
   */
  datacontenttype: string
  /**
   * The actual business data (the original ApiResponse response)
   */
  data: ApiResponse<T>
}

/**
 * The original API response format (kept backward compatible)
 */
export interface ApiResponse<T> {
  code: number
  message: string
  data: T
  timestamp: number
}
```

### Axios Response Interceptor

Add CloudEvents unwrapping to `iboot-portal/src/utils/request.ts`:

```typescript
/**
 * Determine whether the response is a CloudEvent
 */
function isCloudEvent(data: any): boolean {
  return (
    data &&
    typeof data === 'object' &&
    data.specversion === '1.0' &&
    data.id &&
    data.type &&
    data.source &&
    data.datacontenttype === 'application/json' &&
    data.data !== undefined
  )
}

// Response interceptor
service.interceptors.response.use(
  (response: AxiosResponse) => {
    const res = response.data

    // Return Blob data (binary downloads and similar) directly
    if (res instanceof Blob) {
      return res
    }

    // Detect a CloudEvents response
    if (isCloudEvent(res)) {
      // CloudEvents format: unwrap the inner data (ApiResponse)
      const cloudEvent = res as any
      const innerData = cloudEvent.data

      // If the inner data is an ApiResponse
      if (innerData && innerData.code !== undefined) {
        // Show an error message for error responses
        if (innerData.code !== 200) {
          ElMessage({
            message: innerData.message || 'Error',
            type: 'error',
            duration: 5 * 1000
          })
          return Promise.reject(new Error(innerData.message || 'Error'))
        }
        // Success: return the inner data
        return innerData
      }
      // If the inner data format is unexpected, return the raw CloudEvent
      return cloudEvent
    }

    // Non-CloudEvents format: use the existing logic
    if (res.code && res.code !== 200) {
      ElMessage({
        message: res.message || 'Error',
        type: 'error',
        duration: 5 * 1000
      })
      return Promise.reject(new Error(res.message || 'Error'))
    } else {
      return res
    }
  },
  // ... error handling logic
)
```

### Type Compatibility

Frontend business code **needs no changes**, because the Axios interceptor unwraps CloudEvents
automatically and returns the original `ApiResponse<T>` type. All existing components, composables and
stores keep working.

### Frontend Debugging

Inspect CloudEvents information in the browser console:

```typescript
// Inspect the response in the Network panel, or add a log
console.log('[CloudEvent]', {
  id: res.id,
  type: res.type,
  source: res.source,
  time: res.time
})
```

## Endpoint Coverage

CloudEvents response wrapping covers each service's `/api/**` controllers, except Excel export and
download endpoints. Currently system / file / auth / notify / job / workflow / monitor each maintain
their own `CloudEventTypes`, `CloudEventBody` and `CloudEventResponseBodyAdvice`; there is no
cross-service manual endpoint list. Complete paths are defined by each service's OpenAPI and
[docs/zh/23 §8.1](<./23-microservice-foundation-guide.md>).

### Event Types

Response wrapping emits only two types:

| Event type | Description |
|----------|------|
| `com.iboot.response.success` | When `Result.code` indicates success |
| `com.iboot.response.error` | On business exceptions or validation failures |

Constants such as `com.iboot.auth.*` / `com.iboot.user.*` in `CloudEventTypes` are reserved business
event names; the current common response wrapper does not differentiate by business action. Publish
domain events explicitly when needed.

## Response Format Examples

### Success Response Example

**Request**: `GET /api/user/1`

**Response**:
```json
{
  "specversion": "1.0",
  "id": "ce-550e8400-e29b-41d4-a716-446655440000",
  "type": "com.iboot.response.success",
  "source": "/api/user/1",
  "time": "2026-03-11T10:30:00+08:00",
  "datacontenttype": "application/json",
  "data": {
    "code": 200,
    "message": "Operation successful",
    "data": {
      "id": 1,
      "username": "admin",
      "nickname": "Administrator",
      "email": "admin@iboot.com",
      "phone": "13800138000",
      "gender": 1,
      "avatar": "/avatar/default.png",
      "status": 1,
      "userType": 1,
      "deptId": 1,
      "createTime": "2026-01-01T00:00:00"
    },
    "timestamp": 1710123000000
  }
}
```

### Error Response Example

**Request**: `POST /api/user` (duplicate username)

**Response**:
```json
{
  "specversion": "1.0",
  "id": "ce-error-uuid",
  "type": "com.iboot.response.error",
  "source": "/api/user",
  "time": "2026-03-11T10:30:00+08:00",
  "datacontenttype": "application/json",
  "data": {
    "code": 400,
    "message": "Username already exists",
    "data": null,
    "timestamp": 1710123000000
  }
}
```

### Login Response

Login has moved to OAuth2 authorization code + PKCE; `/oauth2/token` in `iboot-auth` returns the
standard token response and no longer goes through the business services' CloudEvents wrapper:

```json
{
  "access_token": "eyJhbGciOiJSUzI1NiIs...",
  "token_type": "Bearer",
  "expires_in": 1800,
  "scope": "openid profile",
  "id_token": "eyJhbGciOiJSUzI1NiIs..."
}
```

### List Query Response Example

**Request**: `GET /api/user/list?pageNum=1&pageSize=10`

**Response**:
```json
{
  "specversion": "1.0",
  "id": "ce-list-uuid",
  "type": "com.iboot.response.success",
  "source": "/api/user/list",
  "time": "2026-03-11T10:30:00+08:00",
  "datacontenttype": "application/json",
  "data": {
    "code": 200,
    "message": "Operation successful",
    "data": [
      {
        "id": 1,
        "username": "admin",
        "nickname": "Administrator"
      }
    ],
    "total": 100,
    "pageNum": 1,
    "pageSize": 10,
    "timestamp": 1710123000000
  }
}
```

## Configuration and Usage

### Automatic Enablement

CloudEvents is **enabled automatically** by default and needs no configuration.

The `CloudEventResponseBodyAdvice` interceptor automatically intercepts all endpoints under `/api/**`
that return `Result<T>` and wraps them in the CloudEvents format.

### Interception Rules

| Rule | Configuration | Description |
|--------|------|------|
| Package path | `com.iboot.system.interfaces` | Package containing all controllers |
| Return type | `Result<T>` | Excludes the `CloudEventBody` type |
| Request path | `/api/**` | Excludes non-API paths |
| Event source | Request URI | For example `/api/user/1` |
| Event type | Based on the response code | 200 means success, otherwise error |

### Global Exception Handler Integration

All `GlobalExceptionHandler` methods return `Result<T>`, so exception responses are also intercepted
and wrapped into CloudEvents by `CloudEventResponseBodyAdvice`.

**Exception handling flow**:

```
Controller throws an exception
    │
    ▼
GlobalExceptionHandler catches it
    │
    ▼
Returns Result.error(code, message)
    │
    ▼
CloudEventResponseBodyAdvice intercepts
    │
    ▼
Wraps into CloudEventBody (type=RESPONSE_ERROR)
    │
    ▼
Returns to the client
```

**Exception response example**:

```json
{
  "specversion": "1.0",
  "id": "ce-error-uuid",
  "type": "com.iboot.response.error",
  "source": "/api/user/1",
  "time": "2026-03-11T10:30:00+08:00",
  "datacontenttype": "application/json",
  "data": {
    "code": 403,
    "message": "No permission",
    "data": null,
    "timestamp": 1710123000000
  }
}
```

**Supported exception types**:
- `BusinessException` - business exception
- `MethodArgumentNotValidException` - parameter validation exception
- `BindException` - parameter binding exception
- `ConstraintViolationException` - constraint violation
- `IllegalArgumentException` - illegal argument
- `DuplicateKeyException` - database unique-key conflict
- `AccessDeniedException` - access denied
- `AuthenticationException` - authentication exception
- `RuntimeException` - runtime exception
- `Exception` - generic exception

### Exceptions

The following are **not** wrapped by CloudEvents:

1. **Export endpoints**: endpoints returning Excel files (such as `/api/user/export`)
2. **Download endpoints**: endpoints returning binary streams (such as `/api/file/download`)
3. **Non-Result returns**: endpoints whose return type is not `Result<T>`
4. **Non-/api paths**: Swagger UI, Actuator endpoints and similar

### Event Type Mapping

The current implementation determines the event type from the response status code:

```java
private String determineEventType(Result<?> result) {
    if (result != null && Objects.equals(result.getCode(), 200)) {
        return CloudEventTypes.RESPONSE_SUCCESS;
    }
    return CloudEventTypes.RESPONSE_ERROR;
}
```

**Note**: the current implementation uses generic event types (`RESPONSE_SUCCESS`/`RESPONSE_ERROR`).
For finer event-type mapping (such as distinguishing `USER_CREATED` and `USER_UPDATED`), extend the
path-matching logic in the interceptor.

### Logging

Enable interceptor logging for debugging and tracing:

```yaml
# application.yml
logging:
  level:
    com.iboot.system.interfaces.advisor.CloudEventResponseBodyAdvice: DEBUG
```

### Frontend Debugging

Inspect CloudEvents information in the browser console:

```typescript
// src/utils/request.ts
service.interceptors.response.use(
  response => {
    const res = response.data

    // Detect and log CloudEvents information
    if (isCloudEvent(res)) {
      console.log('[CloudEvent]', {
        id: res.id,
        type: res.type,
        source: res.source,
        time: res.time
      })
      return res.data
    }

    return res
  }
)
```

## Best Practices

### 1. Event Naming Conventions

- Use **reverse domain name notation**
- Format: `com.iboot.{domain}.{action}`
- Use past-tense verbs: `created`, `updated`, `deleted`, `changed`

### 2. Event Source Design

- The event source should uniquely identify where the event originated
- Use the API path as the event source for easier tracing
- Avoid dynamic parameters (such as user IDs) in the event source

**Recommended**:
```
source: "/api/user/1"
```

**Not recommended**:
```
source: "/api/user/{id}"  // Template form
```

### 3. Event Data Design

- Keep CloudEvents `data` simple and avoid deep nesting
- Mask or encrypt sensitive data (passwords, tokens)
- Use paging or references for large payloads

### 4. Performance Considerations

- CloudEvents wrapping increases response size (about 200-300 bytes)
- For high-frequency endpoints, consider asynchronous event publishing
- Large file downloads and exports do not use CloudEvents

### 5. Event Consumption

```typescript
// Listen for a specific event type
function subscribeToEventType(eventType: string, callback: (event: any) => void) {
  // Dispatch events in the Axios interceptor
  eventBus.on(eventType, callback)
}

// Usage example
subscribeToEventType('com.iboot.user.created', (event) => {
  console.log('User created event:', event)
  // Refresh the user list
  refreshUserList()
})
```

### 6. Cross-Service Event Delivery

The CloudEvents format is easy to pass between services and can integrate with message queues:

```yaml
# Future extension: publish events to a message queue
iboot:
  cloudevents:
    publish-to-kafka: true
    kafka-topic: iboot-events
```

### 7. Event Sourcing

The standardized CloudEvents format enables event sourcing:

```
Command → Aggregate → Event → EventStore → Projection → ReadModel
```

### 8. Monitoring and Alerting

Implement business alerts based on CloudEvents types:

```yaml
# Prometheus alert rules
groups:
  - name: cloudevents
    rules:
      - alert: HighErrorRate
        expr: rate(cloudevents_error_total[5m]) > 0.1
        annotations:
          summary: "High error rate alert"
```

### 9. Debugging Tips

**Backend debugging**:
```bash
# Test an endpoint with curl
curl -H "Authorization: Bearer <token>" \
     https://localhost:8080/api/user/1 | jq

# Verify the CloudEvents fields
curl -s https://localhost:8080/api/user/1 | \
  jq 'has("specversion") and has("id") and has("type") and has("source")'
```

**Frontend debugging**:
```typescript
// Inspect the response in the browser Developer Tools Network panel
// Or add a log in the Axios interceptor
console.log('[CloudEvent]', {
  id: res.id,
  type: res.type,
  source: res.source,
  time: res.time
})
```

## Summary

### Core Value

1. **Standardization**: a unified response format compliant with CloudEvents 1.0
2. **Observability**: event ID, type, source and time metadata aid tracing
3. **Decoupling**: producers and consumers follow one specification
4. **Extensibility**: easy future integration with event-driven architectures

### Technical Highlights

- Automatic interception and wrapping with zero intrusion into business code
- Transparent frontend unwrapping with backward compatibility
- Response wrapping across each service's `/api/**` (except export/download endpoints)
- Two unified event types: `com.iboot.response.success` / `com.iboot.response.error`
- Integrated global exception handling

### Future Plans

1. **Event bus**: frontend event subscription and dispatch
2. **Event persistence**: operation audit logs
3. **Message queue integration**: asynchronous event publishing
4. **Event sourcing**: CQRS architecture support

## Related Documentation

| Document | Description |
|------|------|
| [06 API Integration](./06-api-integration.md) | API conventions, unified response format, error handling |
| [09 Backend Architecture](./09-backend-architecture.md) | DDD layered architecture, global exception handling |
| [11 Observability](./11-observability.md) | Monitoring metrics, logging, alert rules |

## External References

- [CloudEvents specification](https://github.com/cloudevents/spec)
- [CloudEvents website](https://cloudevents.io/)
- [CloudEvents Java SDK](https://github.com/cloudevents/sdk-java)

---

*Last updated: 2026-03-11*
