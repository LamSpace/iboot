# 06 API Integration

> Language: [English](./06-api-integration.md) · [中文](../zh/06-API 集成.md)

## Table of Contents

1. [API Design Conventions](#api-design-conventions)
2. [Authentication and Authorization](#authentication-and-authorization)
3. [Request Wrappers](#request-wrappers)
4. [Endpoint List](#endpoint-list)
5. [Data Formats](#data-formats)
6. [Error Handling](#error-handling)
7. [Best Practices](#best-practices)
8. [Backend Endpoint Implementation](#backend-endpoint-implementation)

## API Design Conventions

### 6.1 RESTful Style

The iBoot backend API follows RESTful design and uses HTTP methods to express resource operations:

| HTTP method | Operation | Example |
|-----------|------|------|
| GET | Query resources | GET /api/user/list |
| POST | Create resources | POST /api/user |
| PUT | Update resources (full) | PUT /api/user |
| PATCH | Update resources (partial) | PATCH /api/user/1 |
| DELETE | Delete resources | DELETE /api/user/1 |

### 6.2 URL Naming Conventions

- Use lowercase letters
- Use **singular** nouns for domain prefixes (`/api/user`, `/api/role`, `/api/file`)
- Use `/list` for list actions and `/tree` for tree resources; avoid verbs such as `get`/`create` in URLs
- When versioning is needed, use the `Accept-Version: 1` request header instead of a version in the path

**Example:**
```
/api/user/list      # User list
/api/user/1         # The user with ID 1
/api/user/export    # Export users
```

### 6.3 Fine-Grained API Versioning

#### Versioning Approach

The iBoot project uses Spring Framework 7.0+ fine-grained API versioning and specifies the API version
through a request header:

| Feature | Description |
|------|------|
| Version header | `Accept-Version: 1` |
| Annotation | `@GetMapping(version = "1", ...)` |
| Version resolver | `HeaderApiVersionResolver` |
| Version optional | Supports requests without a version (for example, SSE endpoints) |

**Request example:**
```bash
# Specify the version through the Accept-Version header
GET /api/user/list
Accept-Version: 1
Authorization: Bearer <token>

# Request without a version (backward compatible)
GET /api/user/list
Authorization: Bearer <token>
```

#### Comparison with Traditional URL Path Versioning

| Approach | Example | Advantages | Disadvantages |
|------|------|------|------|
| Header versioning | `Accept-Version: 1` + `/api/user` | Clean URLs, easy to maintain | Less obvious when debugging |
| URL path versioning | `/api/v1/user` | Visually obvious | Redundant URLs; version upgrades require route changes |

iBoot uses header versioning to keep URLs stable.

#### Versioning Configuration

```java
@Configuration
public class ApiVersionConfig implements WebMvcConfigurer {
    @Override
    public void configureApiVersioning(ApiVersionConfigurer configurer) {
        configurer
            .useVersionResolver(new HeaderApiVersionResolver("Accept-Version"))
            .setVersionRequired(false);  // Do not require a version; allow requests without one (such as SSE connections)
    }
}
```

Configuration notes:
- `HeaderApiVersionResolver("Accept-Version")`: resolves the version from the `Accept-Version` header
- `setVersionRequired(false)`: allows requests without a version for backward compatibility or special endpoints (such as SSE)

#### Controller Example

```java
@RestController
@RequestMapping("/api/user")
public class UserController {

    // API v1 - query the user list
    @GetMapping(version = "1", value = "/list")
    public Result<PageResult<UserResponse>> list(...) {
        // API v1 implementation
    }

    // API v2 - query the user list (extended data structure)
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

#### Multi-Version Coexistence

When an API needs to be upgraded, the old version can be kept while the new version is provided:

```java
@RestController
@RequestMapping("/api/user")
public class UserController {

    // v1: returns basic user information
    @GetMapping(version = "1", value = "/{id}")
    public Result<UserResponseV1> getByIdV1(@PathVariable Long id) {
        User user = userApplicationService.getUserById(id);
        return Result.success(userMapper.toResponseV1(user));
    }

    // v2: returns extended user information (including department and post details)
    @GetMapping(version = "2", value = "/{id}")
    public Result<UserResponseV2> getByIdV2(@PathVariable Long id) {
        User user = userApplicationService.getUserById(id);
        return Result.success(userMapper.toResponseV2(user));
    }
}
```

**Request example:**
```bash
# Service ports only provide HTTPS and require client certificates; the example omits --cacert/--cert/--key (see docs/zh/27 §4)
# Request v1
curl --cacert docker/certs/ca/rootCA.pem \
     --cert docker/certs/services/system.pem --key docker/certs/services/system-key.pem \
     -H "Accept-Version: 1" https://localhost:8080/api/user/1

# Request v2
curl --cacert docker/certs/ca/rootCA.pem \
     --cert docker/certs/services/system.pem --key docker/certs/services/system-key.pem \
     -H "Accept-Version: 2" https://localhost:8080/api/user/1
```

#### Version Compatibility Notes

- **Backward compatibility**: new API versions should remain backward compatible where possible
- **Default version**: when no version is specified, the latest version is used
- **Deprecation**: announce the deprecation date of old versions in advance; it is recommended to keep them for at least 3 months

### 6.4 Query Parameters

List queries support these common parameters:

| Parameter | Type | Default | Description |
|------|------|--------|------|
| pageNum | integer | 1 | Page number |
| pageSize | integer | 10 | Page size |

**Example:**
```
GET /api/user/list?pageNum=1&pageSize=20&username=admin
```

## Authentication and Authorization

### 6.5 Authentication Flow

Browsers and the CLI both use OAuth2 authorization code + PKCE, with authentication handled by the
independent `iboot-auth`:

1. The client redirects to `/oauth2/authorize` with `client_id`, `redirect_uri`, `code_challenge` and `state`.
2. `iboot-auth` shows the login page and validates credentials, failure count and lock state.
3. On success, it redirects back to the client with a one-time authorization code.
4. The client calls `/oauth2/token` with the authorization code and `code_verifier` to obtain an access token.
5. Resource servers verify signatures with the `iboot-auth` JWK public key and check the session and revocation state in shared Redis.
6. Public clients are not issued refresh tokens; a 401 means the session is invalid and the user must log in again.

### 6.5.1 Developer CLI

The command-line client `iboot-cli` uses authorization code + PKCE, calls `/api/**` through the gateway,
and sends `Accept-Version: 1`. The CLI does not duplicate feature-permission or data-scope checks;
both remain server-side. Installation, login and the command list are in
[25 Developer CLI Guide](<./25-developer-cli-guide.md>).

### 6.6 Token Format

**Request header format:**
```
Authorization: Bearer <token>
```

**Token structure:**
```json
{
  "header": {
    "alg": "RS256",
    "typ": "JWT"
  },
  "payload": {
    "sub": "user_id",
    "username": "admin",
    "roles": ["admin"],
    "iat": 1699999999,
    "exp": 1700003599
  },
  "signature": "xxx"
}
```

### 6.7 Token Configuration

| Configuration | Default | Description |
|--------|--------|------|
| access_token validity | 30 minutes | Signed by `iboot-auth` with an RSA private key; resource servers verify with the JWK public key |
| refresh_token validity | 30 minutes | Public clients are not issued refresh tokens |
| Automatic renewal | No | There is no refresh token; a 401 means the session is invalid and the user must log in again |

### 6.8 Permission Annotations

The backend uses Spring Security permission annotations:

| Annotation | Description | Example |
|------|------|------|
| @PreAuthorize | Method-level permission control | @PreAuthorize("hasRole('ADMIN')") |
| @Secured | Role control | @Secured("ROLE_ADMIN") |
| @PermitAll | Allow all users | @PermitAll |
| @AuthenticationPrincipal | Get the current user | @AuthenticationPrincipal UserDetails user |

## Request Wrappers

### 6.9 Frontend Axios Wrapper

**Base configuration:**
```typescript
// utils/request.ts
import axios from 'axios'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'

const request = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 50000
})

// Request interceptor
request.interceptors.request.use(
  config => {
    const userStore = useUserStore()
    if (userStore.token) {
      config.headers.Authorization = `Bearer ${userStore.token}`
    }
    return config
  },
  error => {
    console.error('Request error:', error)
    return Promise.reject(error)
  }
)

// Response interceptor
request.interceptors.response.use(
  response => {
    const res = response.data
    if (res.code !== 200) {
      ElMessage.error(res.message || 'Request failed')
      // TODO: handle special cases such as token expiration
      return Promise.reject(new Error(res.message || 'Request failed'))
    }
    return res.data
  },
  error => {
    console.error('Response error:', error)
    ElMessage.error(error.message || 'Network error')
    return Promise.reject(error)
  }
)

export default request
```

### 6.10 API Module Wrapper

**Example - user management API:**
```typescript
// api/user.ts
import request from '@/utils/request'

export function getUserList(params) {
  return request({
    url: '/user/list',
    method: 'get',
    params
  })
}

export function getUserById(id) {
  return request({
    url: `/user/${id}`,
    method: 'get'
  })
}

export function createUser(data) {
  return request({
    url: '/user',
    method: 'post',
    data
  })
}

export function updateUser(id, data) {
  return request({
    url: '/user',
    method: 'put',
    data
  })
}

export function deleteUser(id) {
  return request({
    url: `/user/${id}`,
    method: 'delete'
  })
}
```

## Endpoint List

> AI chat and knowledge-base endpoints are provided by the independent `iboot-ai` service (8081) and are
> not in the `iboot-system` endpoint list: `POST /api/ai/chat`, `POST /api/ai/chat/stream`,
> `GET /api/ai/conversations`, `GET /api/ai/conversations/{id}/messages`, `GET /api/ai/usage`;
> knowledge-base RAG is `POST /api/ai/rag/chat`, `POST /api/ai/rag/chat/stream`, and knowledge-base/document
> CRUD is under `/api/ai/knowledge-bases/**` and `/api/ai/knowledge-documents/**`; knowledge-graph
> operations are `POST /api/ai/graph/sync` and `GET /api/ai/graph/status` (requires `ai:graph:use`).
> See [22 AI Workbench Guide](./22-ai-workbench-guide.md).

### 6.11 Authentication Endpoints

Authentication is provided by `iboot-auth` (8083); the standard browser entry is OAuth2 / OIDC:

| Endpoint | Method | Description |
|------|------|------|
| /.well-known/openid-configuration | GET | OIDC discovery document |
| /oauth2/authorize | GET | Authorization endpoint (authorization code + PKCE) |
| /oauth2/token | POST | Token endpoint (authorization code exchange, refresh) |
| /oauth2/jwks | GET | Public key set for resource-server signature verification |
| /connect/logout | GET | Logout (RP-Initiated Logout) |
| /login | GET | Login page hosted by the auth service |

The dual-stack window is closed, and the legacy username/password login endpoint is no longer offered.
Only these remain:

| Endpoint | Method | Description |
|------|------|------|
| /api/auth/logout | POST | Revoke the shared session |
| /api/auth/register | POST | Self-registration (opened by a system parameter) |

### 6.11.1 Internationalization Endpoints

| Endpoint | Method | Description |
|------|------|------|
| /i18n/locale | GET | Get the current locale |
| /i18n/locale | POST | Switch the locale |

**Switch-locale request example:**
```bash
POST /api/i18n/locale?locale=en-US
```

**Switch-locale response example:**
```json
{
  "code": 200,
  "message": "Language changed successfully",
  "data": {
    "locale": "en-US"
  }
}
```

**Get-current-locale response example:**
```json
{
  "code": 200,
  "message": "操作成功",
  "data": "zh-CN"
}
```

**Notes:**
- This endpoint requires no authentication; the locale can be switched without logging in
- The locale setting is persisted in a cookie (valid for 1 year)
- The frontend also stores the locale preference in localStorage
- Supported locales: `zh-CN` (Simplified Chinese) and `en-US` (English)

**Login (OAuth2 authorization code + PKCE):**

Browsers no longer submit usernames and passwords to business services; they redirect to the auth service:

1. `GET /oauth2/authorize` with `client_id`, `redirect_uri`, `code_challenge` and `state`.
2. `iboot-auth` shows the login page and the user submits credentials.
3. The callback carries a one-time `code`; the frontend calls `POST /oauth2/token` with `code_verifier`.
4. The token endpoint returns `access_token` (30 minutes) and `id_token`; public clients receive no `refresh_token`.

> Login, logout and registration are handled by `iboot-auth` (8083); the data-scope endpoint
> `GET /api/auth/scope` is still provided by `iboot-system`. Clients access everything through the
> gateway on port 8088

**Token response example:**
```json
{
  "access_token": "eyJhbGciOiJSUzI1NiIs...",
  "token_type": "Bearer",
  "expires_in": 1800,
  "scope": "openid profile",
  "id_token": "eyJhbGciOiJSUzI1NiIs..."
}
```

### 6.12 System Domain Endpoint Conventions

System-domain controllers use a singular prefix `/api/<domain>`, with `/list` for list actions; the
complete paths are defined by each service's OpenAPI.

| Resource | Prefix | Common actions |
|---|---|---|
| User | `/api/user` | `GET /list`, `GET /{id}`, `POST`, `PUT`, `DELETE /{id}`, `PUT /changeStatus`, `PUT /profile/password`, `GET /profile` |
| Role | `/api/role` | `GET /list`, `GET /{id}`, `POST`, `PUT`, `DELETE /{id}`, menu/data permission assignment |
| Menu | `/api/menu` | `GET /list`, `GET /tree`, `POST`, `PUT`, `DELETE /{id}` |
| Department | `/api/dept` | `GET /list`, `GET /tree`, `POST`, `PUT`, `DELETE /{id}` |
| Post | `/api/post` | `GET /list`, `POST`, `PUT`, `DELETE /{id}` |
| Dictionary | `/api/dict` | `GET /type/list`, `GET /data/list`, query by type |
| Parameter | `/api/config` | `GET /list`, `POST`, `PUT`, `DELETE /{id}` |
| Console | `/api/system/consoles` | `GET /{consoleId}/credentials` |
| File | `/api/file` | `POST /upload`, `GET /list`, `GET /download/{id}`, `GET /preview/{id}`, `DELETE /{id}` |
| SSE | `/api/push` | `GET /connect`, `GET /status` (owned by `iboot-notify`) |

> Login uses OAuth2 authorization code + PKCE; `/api/auth/login` has been removed. Use each service's
> `/v3/api-docs` or Swagger UI for the complete endpoint list; services and ports are in
> [docs/zh/23 §8.1](<./23-microservice-foundation-guide.md>).

#### Console Credentials Endpoint

Portal entry pages read console login hints through this endpoint; requests need `Accept-Version: 1`
and responses must not be cached.

```http
GET /api/system/consoles/{consoleId}/credentials
```

Permissions differ by console: Nacos/Sentinel use `governance:nacos` and `governance:sentinel`;
Kibana/Grafana/Prometheus/Alertmanager/Thanos/Tempo use the corresponding `monitor:*`;
Druid uses `monitor:sql`, Swagger uses `monitor:swagger`, and SBA uses `server:list`.

The display mode is controlled by `sys.console.credentials.mode` (environment variable
`SYS_CONSOLE_CREDENTIALS_MODE`), defaulting to `hint`:

```json
// full: development and debugging, includes the plaintext password
{"type":"com.iboot.response.success","source":"/api/system/consoles/nacos/credentials",
 "data":{"code":200,"data":{"consoleId":"nacos","mode":"full","username":"nacos",
 "password":"<development password>","passwordSource":"NACOS_ADMIN_PASSWORD"}}}

// hint: production mode, no password field
{"type":"com.iboot.response.success","source":"/api/system/consoles/nacos/credentials",
 "data":{"code":200,"data":{"consoleId":"nacos","mode":"hint","username":"nacos",
 "passwordSource":"NACOS_ADMIN_PASSWORD"}}}

// none: the console requires no login
{"type":"com.iboot.response.success","source":"/api/system/consoles/druid/credentials",
 "data":{"code":200,"data":{"consoleId":"druid","mode":"none"}}}
```

Unauthorized requests return HTTP 403 without an account or password; unknown consoles return HTTP 404 to the caller.

### 6.18 SSE Push Endpoints

| Endpoint | Method | Description |
|------|------|------|
| /push/connect | GET | Establish an SSE connection (requires a token parameter) |
| /push/status | GET | Get online status |

**SSE connection example:**

```bash
# Connect with curl (the t parameter carries the token; the CA and client certificate are also required)
curl --cacert docker/certs/ca/rootCA.pem \
     --cert docker/certs/services/iboot-notify.pem --key docker/certs/services/iboot-notify-key.pem \
     https://localhost:8084/api/push/connect?t=<YOUR_JWT_TOKEN>
```

**SSE connection response format (text/event-stream):**
```
id: conn-xxx
event: com.iboot.push.connection.established
data: {"userId":1,"connectedAt":"2026-03-12T10:00:00","onlineCount":5}

id: push-msg-xxx
event: com.iboot.push.new.message
data: {"messageId":1,"title":"New message","content":"Hello","messageType":"notice","priority":"0","senderId":2,"sentAt":"2026-03-12T10:00:00"}

id: push-read-xxx
event: com.iboot.push.message.read
data: {"messageId":1,"userId":1,"readAt":"2026-03-12T10:00:00"}

id: heartbeat
event: heartbeat
data: ping
```

**Push event types:**

| Event type | Source | Data format | Description |
|---------|---------|---------|------|
| `com.iboot.push.connection.established` | `/api/push/connect` | `{userId, connectedAt, onlineCount}` | Connection established |
| `com.iboot.push.new.message` | `/api/messages` | `{messageId, title, content, messageType, priority, senderId, sentAt}` | New message push |
| `com.iboot.push.message.read` | `/api/messages/read` | `{messageId, userId, readAt}` | Message read notification |
| `com.iboot.push.system.notification` | `/api/system` | `{title, content, type}` | System notification |
| `heartbeat` | `/api/push/connect` | `ping` | Heartbeat (30-second interval) |

**Frontend usage example:**

```typescript
// Establish the SSE connection (the token is passed as a URL parameter)
const token = useUserStore().token
const url = `${BASE_URL}/api/push/connect?t=${token}`
const eventSource = new EventSource(url)

// Listen for connection establishment
eventSource.addEventListener('com.iboot.push.connection.established', (event) => {
  const data = JSON.parse(event.data)
  console.log('SSE connection established, online users:', data.onlineCount)
})

// Listen for new message pushes
eventSource.addEventListener('com.iboot.push.new.message', (event) => {
  const data = JSON.parse(event.data)
  console.log('New message received:', data.title)
  // Update the notification bell badge
  // Show a message prompt
})

// Listen for message read notifications
eventSource.addEventListener('com.iboot.push.message.read', (event) => {
  const data = JSON.parse(event.data)
  console.log('Message read:', data.messageId)
})

// Listen for heartbeats
eventSource.addEventListener('heartbeat', (event) => {
  console.log('Heartbeat received:', event.data)
})

// Error handling (automatic reconnection)
eventSource.onerror = (error) => {
  console.error('SSE connection error, reconnecting...', error)
  eventSource.close()
  // Reconnect after 3 seconds
  setTimeout(() => {
    window.location.reload() // Or create a new EventSource
  }, 3000)
}
```

**Online status endpoint example:**

```bash
GET /api/push/status
Authorization: Bearer <JWT_TOKEN>
```

**Response example:**
```json
{
  "code": 200,
  "message": "success",
  "data": {
    "online": true,
    "totalOnline": 5
  }
}
```

**Notes:**

1. **Authentication**: because the browser's native `EventSource` cannot set custom headers, the token must be passed as a URL parameter (`?t=xxx` or `?token=xxx`)
2. **HTTPS requirement**: when the token is passed as a URL parameter, production must use HTTPS to prevent token leakage
3. **Reconnection**: SSE reconnects automatically with a default 3-second interval, customizable through the `retry` field
4. **Timeout**: the default timeout is 5 minutes, after which the connection closes and the client must reconnect
5. **Heartbeat keepalive**: the server sends a heartbeat every 30 seconds to keep the connection active

For implementation details, see [15 SSE Push Integration](./15-sse-push.md).

### 6.18.1 Search Endpoint

**Endpoint path**: `GET /api/search`

**Permission**: any logged-in user; no dedicated permission code.

| Parameter | Type | Required | Description |
|------|------|------|------|
| keyword | string | Yes | Search keyword; blank returns an empty result |
| type | string | No | `notice` or `message`; all types by default |
| pageNum | integer | No | Page number, default 1 |
| pageSize | integer | No | Page size, default 10, maximum 100 |

**Response example**:

```json
{
  "code": 200,
  "message": "查询成功",
  "data": [
    {
      "docType": "notice",
      "sourceId": 12,
      "title": "Annual performance review schedule",
      "highlights": ["Annual <em>performance</em> review schedule"],
      "updatedAt": "2026-10-21T09:00:00"
    }
  ],
  "total": 1,
  "pageNum": 1,
  "pageSize": 10
}
```

**Notes**:

- A blank keyword returns an empty result without running a full search.
- An invalid `type` returns HTTP 400 to the caller.
- When Elasticsearch is unavailable, an empty result is returned (HTTP 200) and business writes are unaffected.

```typescript
export function uploadFile(file) {
  const formData = new FormData()
  formData.append('file', file)

  return request({
    url: '/file/upload',
    method: 'post',
    data: formData,
    headers: {
      'Content-Type': 'multipart/form-data'
    }
  })
}
```

### 6.18.2 Approval Endpoints

Approval-center endpoints share the `/api/approval` prefix and require `Accept-Version: 1`.

| Method | Path | Permission | Description |
|------|------|------|------|
| POST | `/api/approval/leave` | `approval:apply` | Submit leave |
| GET | `/api/approval/todo` | `approval:approve` | My tasks |
| GET | `/api/approval/done` | `approval:approve` | My handled tasks |
| GET | `/api/approval/mine` | `approval:apply` | My applications, with `status` filtering |
| GET | `/api/approval/{id}` | Logged in + participant check | Application details and approval history |
| POST | `/api/approval/{id}/approve` | `approval:approve` | Approve |
| POST | `/api/approval/{id}/reject` | `approval:approve` | Reject; `comment` is required |

Submit request example:

```json
{
  "approverId": 2,
  "leaveType": "ANNUAL",
  "startTime": "2026-11-02T09:00:00",
  "endTime": "2026-11-03T18:00:00",
  "reason": "Going home"
}
```

Status values are `PENDING`, `APPROVED` and `REJECTED`; tasks, handled tasks and my applications all
return a paged structure.

### 6.18.3 Data Backup Endpoints

Data-backup endpoints share the `/api/monitor/backup` prefix and require `Accept-Version: 1`.

| Method | Path | Permission | Description |
|------|------|------|------|
| GET | `/api/monitor/backup/records` | `backup:record:list` | Page through backup records with `status` filtering |
| GET | `/api/monitor/backup/records/{id}` | `backup:record:list` | Backup record details |
| POST | `/api/monitor/backup/records` | `backup:record:create` | Manually trigger a full backup |
| GET | `/api/monitor/backup/restores` | `backup:record:list` | Page through drill records with `backupId` filtering |
| GET | `/api/monitor/backup/restores/{id}` | `backup:record:list` | Drill record details |
| POST | `/api/monitor/backup/records/{id}/restore` | `backup:record:restore` | Start a restore drill from a successful backup |
| GET | `/api/monitor/backup/summary` | `backup:record:list` | Backup summary (switch, totals, usage, latest success) |

Constraints:

- Only backups with `status=SUCCESS` can start a drill;
- The drill target is fixed by the server to `iboot_restore_drill`; the API does not accept a client-supplied target database name;
- Only one backup or one drill may run at a time.

### 6.18.4 Agent Tools (iboot-ai → admin)

Agents never connect to the database directly; tools proxy the following admin endpoints with the
caller's token and perform a local pre-check first. Requests carry `Authorization: Bearer <token>` and
`Accept-Version: 1`.

| Tool | Method | Downstream path | Permission | Read-only |
|------|------|----------|------|------|
| `query_users` | GET | `/api/user/list` | `user:list` | Yes |
| `query_login_logs` | GET | `/api/log/login/list` | `loginlog:list` | Yes |
| `query_backup_summary` | GET | `/api/monitor/backup/summary` | `backup:record:list` | Yes |
| `trigger_backup` | POST | `/api/monitor/backup/records` | `backup:record:create` | No (requires confirmation) |

Constraints:

- Identity parameters come only from the login state; `userId`, `deptId` and `token` supplied by the model are ignored;
- Responses strip the `Result` wrapper, limit rows and characters, and mask sensitive fields such as passwords and tokens;
- `trigger_backup` does not send a downstream request without a one-time authorization.

### 6.18.5 Console Channel (/console)

The portal's Druid and API documentation do not use `/api/**`; they are forwarded uniformly through the
gateway's `/console/{service}/**`. The gateway routes to the registry instance by service name, strips
the two `/console/{service}` segments, and passes the remaining path unchanged to the target service:

| Portal path | Target service path | Purpose |
|---|---|---|
| `/console/iboot-auth/druid/index.html` | `https://iboot-auth/druid/index.html` | Module Druid connection pool page |
| `/console/iboot-auth/v3/api-docs` | `https://iboot-auth/v3/api-docs` | Module OpenAPI documentation |

Constraints:

- Only seven modules are registered: `iboot-system`, `iboot-auth`, `iboot-file`, `iboot-job`, `iboot-monitor`, `iboot-notify`, `iboot-workflow`; unregistered service names are not forwarded.
- The gateway's `/console/**` allows only the portal certificate; business-module `/druid/**` allows only the gateway certificate.
- Druid pages use relative resource paths, so their CSS, JS and JSON endpoints also live under `/console/{service}/`.
- API documentation is aggregated in `iboot-system`'s `springdoc.swagger-ui.urls`, and the browser still loads it from the portal origin without connecting directly to module ports.

The aggregated documentation entry is `/swagger-ui/index.html` (served by `iboot-system`); the module
selector at the top comes from `springdoc.swagger-ui.urls`, currently containing `iboot-system`,
`iboot-auth`, `iboot-file`, `iboot-job`, `iboot-monitor`, `iboot-notify` and `iboot-workflow`, all at
`/console/{service}/v3/api-docs`. When adding a module, update the gateway route, the portal module list
and this `urls` list together.

## Data Formats

### 6.19 Unified Response Format

```json
{
  "code": 200,
  "message": "success",
  "data": {},
  "timestamp": 1699999999999
}
```

| Field | Type | Description |
|------|------|------|
| code | integer | Business status code; 200 means success |
| message | string | Response message (internationalized according to the `Accept-Language` header) |
| data | any | Response data |
| timestamp | long | Timestamp |

### 6.19.1 Message-Code Responses

The backend can return responses by message code, and the message content is internationalized
according to the user's locale:

**Request example:**
```java
// Backend code example
return Result.successWithCode("user.login.success", data);
```

**Response example (Chinese environment):**
```json
{
  "code": 200,
  "message": "登录成功",
  "data": {...},
  "timestamp": 1699999999999
}
```

**Response example (English environment):**
```json
{
  "code": 200,
  "message": "Login successful",
  "data": {...},
  "timestamp": 1699999999999
}
```

**Error response example (Chinese environment):**
```json
{
  "code": 500,
  "message": "用户不存在",
  "data": null,
  "timestamp": 1699999999999
}
```

**Error response example (English environment):**
```json
{
  "code": 500,
  "message": "User not found",
  "data": null,
  "timestamp": 1699999999999
}
```

### 6.20 Paged Response Format

```json
{
  "code": 200,
  "message": "success",
  "data": [],
  "total": 100,
  "pageNum": 1,
  "pageSize": 10,
  "timestamp": 1699999999999
}
```

| Field | Type | Description |
|------|------|------|
| data | array | Current page data (`PageResult` extends `Result<List<T>>`) |
| total | long | Total record count |
| pageNum | integer | Current page number, starting at 1 |
| pageSize | integer | Page size |

### 6.21 Request Parameter Formats

**Create/update request body:**
```json
{
  "username": "newuser",
  "password": "password123",
  "nickname": "New user",
  "email": "user@example.com",
  "deptId": 1,
  "roleIds": [1, 2]
}
```

**Query parameters:**
```json
{
  "pageNum": 1,
  "pageSize": 10,
  "username": "admin",
  "status": 1,
  "deptId": 1
}
```

## Error Handling

### 6.22 Business Status Codes

| Status code | Description |
|--------|------|
| 200 | Success |
| 400 | Invalid request parameters |
| 401 | Unauthenticated or token expired |
| 403 | No permission |
| 404 | Resource not found |
| 500 | Internal server error |

### 6.23 Business Error Codes

| Error code | Description | Suggested handling |
|--------|------|----------|
| 1001 | Incorrect username or password | Ask the user to check credentials |
| 1002 | User disabled | Contact the administrator |
| 1003 | Invalid token | Log in again |
| 1004 | Token expired | Refresh the token or log in again |
| 1005 | Account logged in elsewhere | Prompt the user or force logout |
| 2001 | Parameter validation failed | Check the request parameters |
| 2002 | Data not found | Check the resource ID |
| 2003 | Data already exists | Change the input |
| 3001 | Insufficient permission | Contact the administrator for authorization |

### 6.24 Frontend Error Handling

```typescript
// Global error handling
request.interceptors.response.use(
  response => {
    const res = response.data
    if (res.code !== 200) {
      handleBusinessError(res.code, res.message)
      return Promise.reject(new Error(res.message))
    }
    return res.data
  },
  error => {
    handleHttpError(error)
    return Promise.reject(error)
  }
)

function handleBusinessError(code: number, message: string) {
  switch (code) {
    case 1003:
    case 1004:
      // Invalid or expired token; log in again
      redirectToLogin()
      break
    case 1005:
      // Account replaced by another login
      ElMessageBox.confirm('Your account has logged in elsewhere. Please log in again.', 'Notice', {
        confirmButtonText: 'Log in again',
        type: 'warning'
      }).then(() => {
        redirectToLogin()
      })
      break
    default:
      ElMessage.error(message)
  }
}

function handleHttpError(error: any) {
  switch (error.response?.status) {
    case 401:
      ElMessage.error('Unauthorized. Please log in again.')
      redirectToLogin()
      break
    case 403:
      ElMessage.error('No permission')
      break
    case 404:
      ElMessage.error('Resource not found')
      break
    case 500:
      ElMessage.error('Server error')
      break
    default:
      ElMessage.error(error.message || 'Network error')
  }
}
```

## Best Practices

### 6.24 Request Optimization

**Prevent duplicate submissions:**
```typescript
// Use a request queue to prevent duplicate submissions
const pendingRequests = new Map()

function addPendingRequest(key: string, cancel: () => void) {
  if (pendingRequests.has(key)) {
    pendingRequests.get(key)() // Cancel the previous request
  }
  pendingRequests.set(key, cancel)
}

function removePendingRequest(key: string) {
  pendingRequests.delete(key)
}

// Use it in the request interceptor
request.interceptors.request.use(config => {
  const key = `${config.method}:${config.url}`
  config.cancelToken = new axios.CancelToken(cancel => {
    addPendingRequest(key, cancel)
  })
  return config
})

// Remove it in the response interceptor
request.interceptors.response.use(response => {
  const key = `${response.config.method}:${response.config.url}`
  removePendingRequest(key)
  return response
})
```

### 6.25 Cache Strategy

**API data caching:**
```typescript
const cache = new Map<string, { data: any; timestamp: number }>()
const CACHE_TTL = 5 * 60 * 1000 // 5 minutes

function getCache(key: string) {
  const item = cache.get(key)
  if (item && Date.now() - item.timestamp < CACHE_TTL) {
    return item.data
  }
  return null
}

function setCache(key: string, data: any) {
  cache.set(key, { data, timestamp: Date.now() })
}

// Usage example
export function getDictData(type: string) {
  const cacheKey = `dict:${type}`
  const cached = getCache(cacheKey)
  if (cached) {
    return Promise.resolve(cached)
  }

  return request({
    url: `/dict/data/type/${type}`,
    method: 'get'
  }).then(data => {
    setCache(cacheKey, data)
    return data
  })
}
```

### 6.26 Request Retries

```typescript
import axiosRetry from 'axios-retry'

axiosRetry(request, {
  retries: 3,
  retryDelay: axiosRetry.exponentialDelay,
  retryCondition: error => {
    return axiosRetry.isNetworkOrIdempotentRequestError(error) ||
           error.response?.status === 500
  }
})
```

### 6.27 Export

```typescript
export function exportUsers(params) {
  return request({
    url: '/user/export',
    method: 'get',
    params,
    responseType: 'blob' // Important: set to blob to download the file
  })
}
```

## Backend Endpoint Implementation

### 6.28 Controller Implementation

**Complete UserController implementation:**

> The Lombok annotations in the example only omit boilerplate. The project does not use Lombok; real code uses explicit constructors and accessors.

```java
package com.iboot.system.interfaces.controller;

import com.iboot.kernel.web.Result;
import com.iboot.system.interfaces.dto.user.CreateUserRequest;
import com.iboot.system.interfaces.dto.user.UserResponse;
import com.iboot.system.application.service.UserApplicationService;
import com.iboot.system.application.dto.UserDTO;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * User management controller
 *
 * Handles HTTP requests related to users, including create, query, update and delete
 *
 * @author iBoot
 */
@Tag(name = "User Management", description = "User management APIs")
@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    private final UserApplicationService userApplicationService;

    @PostMapping
    @Operation(summary = "Create user")
    public ResponseEntity<Result<UserResponse>> createUser(
            @Valid @RequestBody CreateUserRequest request) {
        UserDTO userDTO = userApplicationService.createUser(request.toCommand());
        return ResponseEntity.ok(Result.success(UserResponse.fromDTO(userDTO)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get user details")
    public ResponseEntity<Result<UserResponse>> getUser(@PathVariable Long id) {
        UserDTO userDTO = userApplicationService.getUserById(id);
        return ResponseEntity.ok(Result.success(UserResponse.fromDTO(userDTO)));
    }

    @GetMapping
    @Operation(summary = "Query users by page")
    public ResponseEntity<Result<PageResult<UserResponse>>> getUsers(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) Integer status) {
        PageResult<UserDTO> page = userApplicationService.getUsers(pageNum, pageSize, username, status);
        return ResponseEntity.ok(Result.success(page.map(UserResponse::fromDTO)));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update user")
    public ResponseEntity<Result<UserResponse>> updateUser(
            @PathVariable Long id,
            @Valid @RequestBody CreateUserRequest request) {
        UserDTO userDTO = userApplicationService.updateUser(id, request.toCommand());
        return ResponseEntity.ok(Result.success(UserResponse.fromDTO(userDTO)));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete user")
    public ResponseEntity<Result<Void>> deleteUser(@PathVariable Long id) {
        userApplicationService.deleteUser(id);
        return ResponseEntity.ok(Result.success());
    }

    @PatchMapping("/{id}/password")
    @Operation(summary = "Change password")
    public ResponseEntity<Result<Void>> changePassword(
            @PathVariable Long id,
            @RequestBody PasswordChangeRequest request) {
        userApplicationService.changePassword(id, request.oldPassword(), request.newPassword());
        return ResponseEntity.ok(Result.success());
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Change user status")
    public ResponseEntity<Result<Void>> changeStatus(
            @PathVariable Long id,
            @RequestParam Integer status) {
        userApplicationService.changeStatus(id, status);
        return ResponseEntity.ok(Result.success());
    }

    @GetMapping("/me")
    @Operation(summary = "Get current user information")
    public ResponseEntity<Result<UserResponse>> getCurrentUser() {
        UserDTO userDTO = userApplicationService.getCurrentUser();
        return ResponseEntity.ok(Result.success(UserResponse.fromDTO(userDTO)));
    }
}
```

### 6.29 Unified Response Result

**Result utility class:**

```java
package com.iboot.kernel.web;

import lombok.Data;
import java.io.Serializable;

/**
 * Unified response result wrapper
 *
 * @param <T> data type
 */
@Data
public class Result<T> implements Serializable {

    private Integer code;
    private String message;
    private T data;
    private Long timestamp;

    public Result() {
        this.timestamp = System.currentTimeMillis();
    }

    public static <T> Result<T> success() {
        return success(null);
    }

    public static <T> Result<T> success(T data) {
        Result<T> result = new Result<>();
        result.setCode(200);
        result.setMessage("success");
        result.setData(data);
        return result;
    }

    public static <T> Result<T> error(String message) {
        Result<T> result = new Result<>();
        result.setCode(500);
        result.setMessage(message);
        return result;
    }

    public static <T> Result<T> error(Integer code, String message) {
        Result<T> result = new Result<>();
        result.setCode(code);
        result.setMessage(message);
        return result;
    }
}
```

### 6.30 Paged Result Wrapper

**PageResult implementation:**

```java
package com.iboot.kernel.web;

import lombok.Data;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Paged result wrapper
 *
 * @param <T> data type
 */
@Data
public class PageResult<T> {

    private List<T> list;
    private Long total;
    private Integer page;
    private Integer size;
    private Integer pages;

    public PageResult() {}

    public PageResult(List<T> list, Long total, Integer page, Integer size) {
        this.list = list;
        this.total = total;
        this.page = page;
        this.size = size;
        this.pages = (int) Math.ceil((double) total / size);
    }

    public static <T> PageResult<T> of(List<T> list, Long total, Integer page, Integer size) {
        return new PageResult<>(list, total, page, size);
    }

    /**
     * Convert the data type
     */
    public <R> PageResult<R> map(Function<T, R> converter) {
        List<R> newList = list.stream().map(converter).collect(Collectors.toList());
        return new PageResult<>(newList, total, page, size);
    }
}
```

### 6.31 Global Exception Handling

**GlobalExceptionHandler implementation:**

```java
package com.iboot.system.common.exception;

import com.iboot.kernel.web.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Global exception handler
 *
 * @author iBoot
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * Handle business exceptions
     */
    @ExceptionHandler(BusinessException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleBusinessException(BusinessException e) {
        log.warn("Business exception: {}", e.getMessage());
        return Result.error(e.getCode(), e.getMessage());
    }

    /**
     * Handle parameter validation exceptions
     */
    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleValidationException(Exception e) {
        String message = extractValidationError(e);
        log.warn("Parameter validation failed: {}", message);
        return Result.error(400, message);
    }

    /**
     * Handle authentication failures
     */
    @ExceptionHandler(BadCredentialsException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Void> handleBadCredentialsException(BadCredentialsException e) {
        log.warn("Authentication failed: {}", e.getMessage());
        return Result.error(401, "Incorrect username or password");
    }

    /**
     * Handle insufficient permissions
     */
    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result<Void> handleAccessDeniedException(AccessDeniedException e) {
        log.warn("Insufficient permission: {}", e.getMessage());
        return Result.error(403, "No permission");
    }

    /**
     * Handle generic exceptions
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleException(Exception e) {
        log.error("System exception:", e);
        return Result.error("System busy. Please try again later.");
    }

    private String extractValidationError(Exception e) {
        if (e instanceof MethodArgumentNotValidException ex) {
            return ex.getBindingResult().getAllErrors().stream()
                .map(error -> error.getDefaultMessage())
                .findFirst()
                .orElse("Parameter validation failed");
        }
        if (e instanceof BindException ex) {
            return ex.getBindingResult().getAllErrors().stream()
                .map(error -> error.getDefaultMessage())
                .findFirst()
                .orElse("Parameter validation failed");
        }
        return "Parameter validation failed";
    }
}
```

### 6.32 DDD Layer Interaction Flow

**Complete request processing flow:**

```
┌─────────────────┐
│  HTTP request   │
│  POST /api/user │
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│ UserController  │  ← interfaces layer: receive request, validate parameters
│  - @Valid       │
│  - @RequestBody │
└────────┬────────┘
         │ CreateUserRequest.toCommand()
         ▼
┌─────────────────┐
│ UserApplication │  ← application layer: orchestrate the business process
│ Service         │
│  - validate username │
│  - encrypt password  │
│  - create entity     │
│  - save user         │
│  - publish event     │
└────────┬────────┘
         │
         ├─────────────────┐
         │                 │
         ▼                 ▼
┌─────────────────┐ ┌─────────────────┐
│ UserRepository  │ │ PasswordService │  ← domain layer: business logic
│ (interface)     │ │ (domain service) │
└────────┬────────┘ └─────────────────┘
         │
         ▼
┌─────────────────┐
│ UserRepository  │  ← infrastructure layer: persistence implementation
│ Impl            │
│  - PO conversion     │
│  - MyBatis calls     │
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│ UserMapper      │
│ (MyBatis)       │
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│ MySQL           │
│ (database)      │
└─────────────────┘
```

### 6.33 API Documentation (Swagger)

**Swagger configuration:**

```java
package com.iboot.system.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.components.Components;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger/OpenAPI configuration
 *
 * @author iBoot
 */
@Configuration
public class SwaggerConfig {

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

## Related Documentation

### 6.34 Further Reading

- **[09 Backend Architecture](./09-backend-architecture.md)** - Backend API design conventions and security architecture
- **[10 Backend Configuration](./10-backend-configuration.md)** - JWT authentication configuration and Swagger/OpenAPI configuration

**Access addresses:**
- Portal aggregated documentation (recommended): `https://localhost:5173/swagger-ui/index.html`, switch between the seven business modules at the top
- Module documentation: through the gateway at `/console/{service}/v3/api-docs`
- Direct `https://localhost:8080/swagger-ui.html` requires a client certificate
