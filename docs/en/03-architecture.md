# 03 Architecture

> Language: [English](./03-architecture.md) · [中文](../zh/03-架构设计.md)

## Table of Contents

1. [System Architecture Overview](#system-architecture-overview)
2. [DDD Layered Architecture](#ddd-layered-architecture)
3. [Project Structure](#project-structure)
4. [Core Components](#core-components)
5. [Data Flow Design](#data-flow-design)
6. [Permission Model](#permission-model)
7. [Cache Architecture](#cache-architecture)
8. [Logging and Monitoring](#logging-and-monitoring)
9. [Related Documentation](#related-documentation)

## System Architecture Overview

### 3.1 Overall Architecture

```
Clients: browser (Vue 3 portal) / developer CLI / mini program (planned)
        │  HTTPS · OAuth2/OIDC + PKCE
        ▼
iboot-portal (the only public entry, nginx container 8443 → host 443 / Vite 5173)
        │  /iboot/api reverse proxy
        ▼
iboot-gateway :8088 (routing, CORS, rate limiting, SSE passthrough)
        │  Nacos service discovery
        ▼
Eight business services :8080-:8087
  system · ai · file · auth · notify · job · workflow · monitor
        │
        ▼
Data and infrastructure
  MySQL · Redis · Elasticsearch · Silo · Nacos · RocketMQ
  Kafka · Seata · OPA · SPIRE · Tempo

Side channels: iboot-ops :8089 · Sentinel Dashboard :8858 · Nacos console :8849
```

> The AI service has been an independent deployment unit since phase 1: it does not run inside the
> `iboot-system` process, shares Redis sessions, and the resource server verifies signatures with the
> JWK public key from `iboot-auth`; the frontend reaches it through the portal proxy. See
> [22 AI Workbench Guide](./22-ai-workbench-guide.md).

### 3.2 Technical Architecture Characteristics

1. **Frontend/backend separation**: the frontend handles presentation and interaction, the backend provides APIs, and the portal is the only public entry.
2. **Microservices are actually split**: eight business services, the gateway and the operations console start and stop independently; services address each other by Nacos service name without going through the gateway; table ownership and read-only contracts constrain boundaries.
3. **Zero trust on by default**: service-to-service mTLS, SPIFFE identity, path-level authorization, OPA decisions and per-service credentials.
4. **Async and consistency**: Seata AT/TCC handles cross-service invariants; approval notifications use a producer-side outbox + RocketMQ; logs use Kafka buffering and do not mix with business events.
5. **Observability**: Micrometer + Prometheus/Grafana, ELK and Tempo collect metrics, logs and traces together.
6. **Containerized deployment**: the full Compose mode runs; Helm/ACK is in [ROADMAP §5](../../ROADMAP.md) (Chinese).

### 3.2.1 Deployment Network Zones

A full Docker deployment divides containers into four networks, and the host exposes only the portal:

| Network | Members | Boundary |
|---|---|---|
| `edge` | portal, gateway, system service, operations console | single portal entry |
| `app` | gateway, operations console, eight business services, OPA, Prometheus | service-to-service calls, authorization decisions and metrics scraping |
| `data` | MySQL, Redis, Silo, Elasticsearch, Nacos, Seata, Kafka, RocketMQ, Tempo, Neo4j and business services | data plane |
| `obs` | Prometheus, Grafana, Alertmanager, Thanos, SkyWalking, exporters | observability components |

The portal joins only `edge`, so it cannot resolve or connect to `mysql`, `redis`, `elasticsearch` or
`nacos`; `scripts/regress/exposure.sh` checks this boundary in both directions. On the host, only the
portal `80/443` binds `0.0.0.0`; all other ports bind `127.0.0.1`. The full port and member table is in
[`docker/README.md`](../../docker/README.en.md).

## DDD Layered Architecture

### 3.3 Domain-Driven Design Overview

The iBoot backend uses DDD (Domain-Driven Design), dividing the system into these layers:

```
┌─────────────────────────────────────┐
│         Interfaces Layer            │  interfaces
│    (Controllers, DTOs, Requests)    │
├─────────────────────────────────────┤
│       Application Layer             │  application
│  (Services, Application Events)     │
├─────────────────────────────────────┤
│          Domain Layer               │  domain
│ (Entities, Value Objects, Events)   │
├─────────────────────────────────────┤
│      Infrastructure Layer           │  infrastructure
│  (Repositories, Persistence, external services) │
└─────────────────────────────────────┘
```

**Inter-layer dependency rules:**

```
┌─────────────────────────────────────────────────────────┐
│                Dependency Inversion Principle (DIP)     │
├─────────────────────────────────────────────────────────┤
│                                                         │
│  interfaces ──────────────────► application             │
│     │                              │                    │
│     │                              │                    │
│     ▼                              ▼                    │
│  infrastructure ◄─────────────── domain                 │
│     │              (core business, no external deps)    │
│     │                              │                    │
│     └──────────┬───────────────────┘                    │
│                │                                        │
│                ▼                                        │
│         repository, persistence and external service implementations │
│                                                         │
└─────────────────────────────────────────────────────────┘
```

**Core design principles:**

| Principle | Description | Implementation |
|------|------|----------|
| Single responsibility | Each layer has one specific responsibility | Strict package structure |
| Dependency inversion | High-level layers do not depend on low-level ones; low-level layers implement high-level interfaces | Repository pattern, interface-oriented programming |
| Pure domain | The domain layer does not depend on external frameworks or technical details | Plain POJOs, interface isolation |
| Clear boundaries | Layers exchange data through DTOs | Explicit object conversion boundaries |

### 3.4 Layer Responsibilities

#### Interfaces Layer

**Responsibilities:**
- Receive user requests and validate parameters
- Call application services to process business logic
- Return responses
- Handle HTTP concerns such as CORS and authentication

**Components:**
- `@RestController`: RESTful API controllers
- `@RequestBody` / `@ResponseBody`: request/response bodies
- DTO (Data Transfer Object)
- Request/Response objects

**Code example - UserController:**

> The Lombok annotations in the examples only omit boilerplate. The project does not use Lombok; real code uses explicit constructors and accessors.

```java
package com.iboot.system.interfaces.controller;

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
@Tag(name = "User Management")
@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    private final UserApplicationService userApplicationService;

    @PostMapping
    @Operation(summary = "Create user")
    public ResponseEntity<UserResponse> createUser(
            @Valid @RequestBody CreateUserRequest request) {
        UserDTO userDTO = userApplicationService.createUser(request.toCommand());
        return ResponseEntity.ok(UserResponse.fromDTO(userDTO));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get user details")
    public ResponseEntity<UserResponse> getUser(@PathVariable Long id) {
        UserDTO userDTO = userApplicationService.getUserById(id);
        return ResponseEntity.ok(UserResponse.fromDTO(userDTO));
    }

    @GetMapping
    @Operation(summary = "Query users by page")
    public ResponseEntity<PageResult<UserResponse>> getUsers(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        PageResult<UserDTO> page = userApplicationService.getUsers(pageNum, pageSize);
        return ResponseEntity.ok(page.map(UserResponse::fromDTO));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update user")
    public ResponseEntity<UserResponse> updateUser(
            @PathVariable Long id,
            @Valid @RequestBody CreateUserRequest request) {
        UserDTO userDTO = userApplicationService.updateUser(id, request.toCommand());
        return ResponseEntity.ok(UserResponse.fromDTO(userDTO));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete user")
    public ResponseEntity<Void> deleteUser(@PathVariable Long id) {
        userApplicationService.deleteUser(id);
        return ResponseEntity.noContent().build();
    }
}
```

**Code example - request DTO:**

```java
package com.iboot.system.interfaces.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Create user request
 */
@Schema(description = "Create user request")
public record CreateUserRequest(

    @Schema(description = "Username", example = "zhangsan")
    @NotBlank(message = "Username cannot be blank")
    @Size(min = 2, max = 50, message = "Username length must be between 2 and 50")
    String username,

    @Schema(description = "Password", example = "123456")
    @NotBlank(message = "Password cannot be blank")
    @Size(min = 6, max = 100, message = "Password length must be between 6 and 100")
    String password,

    @Schema(description = "Nickname", example = "John")
    @Size(max = 50, message = "Nickname length cannot exceed 50")
    String nickname,

    @Schema(description = "Email", example = "zhangsan@example.com")
    @Email(message = "Invalid email format")
    String email,

    @Schema(description = "Phone", example = "13800138000")
    String phone,

    @Schema(description = "Department ID", example = "1")
    Long deptId,

    @Schema(description = "Role ID list", example = "[1, 2]")
    List<Long> roleIds
) {
    public CreateUserCommand toCommand() {
        return new CreateUserCommand(username, password, nickname, email, phone, deptId, roleIds);
    }
}
```

**Code example - response DTO:**

```java
package com.iboot.system.interfaces.dto.user;

import com.iboot.system.application.dto.UserDTO;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/**
 * User response
 */
@Schema(description = "User response")
public record UserResponse(
    @Schema(description = "User ID") Long id,
    @Schema(description = "Username") String username,
    @Schema(description = "Nickname") String nickname,
    @Schema(description = "Email") String email,
    @Schema(description = "Phone") String phone,
    @Schema(description = "Department ID") Long deptId,
    @Schema(description = "Department name") String deptName,
    @Schema(description = "Role list") List<RoleInfo> roles,
    @Schema(description = "Status 0-disabled 1-normal") Integer status,
    @Schema(description = "Creation time") LocalDateTime createTime
) {
    public static UserResponse fromDTO(UserDTO dto) {
        return new UserResponse(
            dto.id(), dto.username(), dto.nickname(), dto.email(),
            dto.phone(), dto.deptId(), dto.deptName(),
            dto.roles().stream().map(RoleInfo::fromDTO).toList(),
            dto.status(), dto.createTime()
        );
    }

    public record RoleInfo(
        @Schema(description = "Role ID") Long id,
        @Schema(description = "Role code") String code,
        @Schema(description = "Role name") String name
    ) {
        public static RoleInfo fromDTO(UserDTO.RoleDTO roleDTO) {
            return new RoleInfo(roleDTO.id(), roleDTO.code(), roleDTO.name());
        }
    }
}
```

#### Application Layer

**Responsibilities:**
- Orchestrate business processes
- Call domain services and repositories
- Manage transactions
- Publish domain events

**Components:**
- `@Service`: application services
- Application DTO
- Application Events

**Code example - UserApplicationService:**

```java
package com.iboot.system.application.service;

import com.iboot.system.application.dto.UserDTO;
import com.iboot.system.application.dto.command.CreateUserCommand;
import com.iboot.system.application.dto.command.UpdateUserCommand;
import com.iboot.system.domain.model.entity.User;
import com.iboot.system.domain.model.event.UserCreatedEvent;
import com.iboot.system.domain.model.event.UserUpdatedEvent;
import com.iboot.system.domain.repository.UserRepository;
import com.iboot.system.domain.service.PasswordService;
import com.iboot.system.infrastructure.persistence.po.UserPO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * User application service
 *
 * Orchestrates user-related business logic and workflow
 *
 * @author iBoot
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
public class UserApplicationService {

    private final UserRepository userRepository;
    private final PasswordService passwordService;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Create a user
     *
     * Business logic:
     * 1. Check whether the username exists
     * 2. Encrypt the password
     * 3. Create the user entity
     * 4. Save the user
     * 5. Publish the user-created event
     *
     * @param command create-user command
     * @return user DTO
     */
    public UserDTO createUser(CreateUserCommand command) {
        // 1. Check whether the username exists
        if (userRepository.existsByUsername(command.username())) {
            throw new BusinessException("Username already exists");
        }

        // 2. Encrypt the password
        String encodedPassword = passwordService.encode(command.password());

        // 3. Create the user entity
        User user = User.create(
            command.username(),
            encodedPassword,
            command.nickname(),
            command.email(),
            command.phone(),
            command.deptId(),
            command.roleIds()
        );

        // 4. Save the user
        userRepository.save(user);

        // 5. Publish the domain event
        eventPublisher.publishEvent(new UserCreatedEvent(this, user.getId()));

        log.info("User created, userId: {}", user.getId());

        return UserDTO.fromDomain(user);
    }

    /**
     * Update a user
     *
     * @param id user ID
     * @param command update-user command
     * @return user DTO
     */
    public UserDTO updateUser(Long id, UpdateUserCommand command) {
        User user = userRepository.findById(id)
            .orElseThrow(() -> new BusinessException("User not found"));

        // Update user information
        user.updateInfo(command.nickname(), command.email(), command.phone(), command.deptId());

        // Update roles
        if (command.roleIds() != null) {
            user.updateRoles(command.roleIds());
        }

        userRepository.save(user);

        // Publish the domain event
        eventPublisher.publishEvent(new UserUpdatedEvent(this, user.getId()));

        return UserDTO.fromDomain(user);
    }

    /**
     * Delete a user
     *
     * @param id user ID
     */
    public void deleteUser(Long id) {
        User user = userRepository.findById(id)
            .orElseThrow(() -> new BusinessException("User not found"));

        // Logical delete
        user.delete();
        userRepository.save(user);

        log.info("User deleted, userId: {}", id);
    }

    /**
     * Change the password
     *
     * @param id user ID
     * @param oldPassword old password
     * @param newPassword new password
     */
    public void changePassword(Long id, String oldPassword, String newPassword) {
        User user = userRepository.findById(id)
            .orElseThrow(() -> new BusinessException("User not found"));

        // Verify the old password
        if (!passwordService.matches(oldPassword, user.getPassword())) {
            throw new BusinessException("Incorrect current password");
        }

        // Update the password
        user.changePassword(passwordService.encode(newPassword));
        userRepository.save(user);

        log.info("Password changed, userId: {}", id);
    }

    /**
     * Get a user by ID
     *
     * @param id user ID
     * @return user DTO
     */
    @Transactional(readOnly = true)
    public UserDTO getUserById(Long id) {
        User user = userRepository.findById(id)
            .orElseThrow(() -> new BusinessException("User not found"));
        return UserDTO.fromDomain(user);
    }

    /**
     * Query users by page
     *
     * @param pageNum page number
     * @param pageSize page size
     * @return paged result
     */
    @Transactional(readOnly = true)
    public PageResult<UserDTO> getUsers(int pageNum, int pageSize) {
        Page<User> page = userRepository.findAll(pageNum, pageSize);
        return PageResult.of(
            page.getContent().stream()
                .map(UserDTO::fromDomain)
                .toList(),
            page.getTotalElements(),
            pageNum,
            pageSize
        );
    }
}
```

#### Domain Layer

**Responsibilities:**
- Implement core business logic
- Define the domain model
- Define repository interfaces
- Publish domain events

**Components:**
- Entity
- Value Object
- Repository Interface
- Domain Service
- Domain Event

**Code example - User entity:**

```java
package com.iboot.system.domain.model.entity;

import com.iboot.system.domain.model.vo.UserProfile;
import com.iboot.system.domain.model.valueobject.RoleId;
import com.iboot.system.common.exception.BusinessException;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * User entity
 *
 * The user is a core domain model, carrying basic information, roles and permissions
 *
 * @author iBoot
 */
@Slf4j
@Getter
public class User {

    private Long id;
    private UserProfile profile;
    private String password;
    private Long deptId;
    private List<RoleId> roleIds;
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private boolean deleted;

    // Status constants
    public static final int STATUS_DISABLED = 0;
    public static final int STATUS_NORMAL = 1;

    /**
     * Create a user
     *
     * @param username username
     * @param password encrypted password
     * @param nickname nickname
     * @param email email
     * @param phone phone
     * @param deptId department ID
     * @param roleIds role ID list
     * @return user entity
     */
    public static User create(String username, String password, String nickname,
                               String email, String phone, Long deptId, List<Long> roleIds) {
        User user = new User();
        user.profile = new UserProfile(username, nickname, email, phone);
        user.password = password;
        user.deptId = deptId;
        user.roleIds = roleIds != null ? roleIds.stream().map(RoleId::new).toList() : new ArrayList<>();
        user.status = STATUS_NORMAL;
        user.createTime = LocalDateTime.now();
        user.updateTime = LocalDateTime.now();
        user.deleted = false;
        return user;
    }

    /**
     * Update user information
     *
     * @param nickname nickname
     * @param email email
     * @param phone phone
     * @param deptId department ID
     */
    public void updateInfo(String nickname, String email, String phone, Long deptId) {
        this.profile = this.profile.update(nickname, email, phone);
        this.deptId = deptId;
        this.updateTime = LocalDateTime.now();
    }

    /**
     * Update roles
     *
     * @param roleIds role ID list
     */
    public void updateRoles(List<Long> roleIds) {
        this.roleIds = roleIds.stream().map(RoleId::new).toList();
        this.updateTime = LocalDateTime.now();
    }

    /**
     * Change the password
     *
     * @param newPassword new password
     */
    public void changePassword(String newPassword) {
        this.password = newPassword;
        this.updateTime = LocalDateTime.now();
    }

    /**
     * Delete the user (logical delete)
     */
    public void delete() {
        this.deleted = true;
        this.updateTime = LocalDateTime.now();
    }

    /**
     * Enable the user
     */
    public void enable() {
        this.status = STATUS_NORMAL;
        this.updateTime = LocalDateTime.now();
    }

    /**
     * Disable the user
     */
    public void disable() {
        this.status = STATUS_DISABLED;
        this.updateTime = LocalDateTime.now();
    }

    /**
     * Get the role ID set
     */
    public Set<Long> getRoleIds() {
        return roleIds.stream().map(RoleId::getId).collect(Collectors.toSet());
    }

    /**
     * Check whether the user is active
     */
    public void checkStatus() {
        if (deleted) {
            throw new BusinessException("User has been deleted");
        }
        if (status != STATUS_NORMAL) {
            throw new BusinessException("User has been disabled");
        }
    }
}
```

**Code example - UserRepository interface:**

```java
package com.iboot.system.domain.repository;

import com.iboot.system.domain.model.entity.User;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.Optional;

/**
 * User repository interface
 *
 * Defines data access and persistence operations for the user entity
 * Follows the dependency inversion principle and is implemented by the infrastructure layer
 *
 * @author iBoot
 */
public interface UserRepository {

    /**
     * Find a user by ID
     *
     * @param id user ID
     * @return user entity
     */
    Optional<User> findById(Long id);

    /**
     * Find a user by username
     *
     * @param username username
     * @return user entity
     */
    Optional<User> findByUsername(String username);

    /**
     * Check whether the username exists
     *
     * @param username username
     * @return whether it exists
     */
    boolean existsByUsername(String username);

    /**
     * Save a user
     *
     * @param user user entity
     */
    void save(User user);

    /**
     * Delete a user
     *
     * @param id user ID
     */
    void deleteById(Long id);

    /**
     * Query users by page
     *
     * @param pageNum page number
     * @param pageSize page size
     * @return paged result
     */
    Page<User> findAll(int pageNum, int pageSize);

    /**
     * Find users by role ID
     *
     * @param roleId role ID
     * @return user list
     */
    List<User> findByRoleId(Long roleId);
}
```

**Code example - UserProfile value object:**

```java
package com.iboot.system.domain.model.vo;

import lombok.EqualsAndHashCode;
import lombok.Getter;

/**
 * User profile value object
 *
 * A value object is immutable and defined by its attribute values
 * It encapsulates the user's basic information
 *
 * @author iBoot
 */
@Getter
@EqualsAndHashCode
public class UserProfile {

    private final String username;
    private final String nickname;
    private final String email;
    private final String phone;

    public UserProfile(String username, String nickname, String email, String phone) {
        // Value objects validate on creation
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username cannot be blank");
        }
        this.username = username;
        this.nickname = nickname;
        this.email = email;
        this.phone = phone;
    }

    /**
     * Update information (returns a new value object)
     */
    public UserProfile update(String nickname, String email, String phone) {
        return new UserProfile(
            this.username,
            nickname != null ? nickname : this.nickname,
            email != null ? email : this.email,
            phone != null ? phone : this.phone
        );
    }
}
```

**Code example - domain event:**

```java
package com.iboot.system.domain.model.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * User created event
 *
 * Domain events decouple the domain layer from other layers
 * After the event is published, listeners handle the follow-up logic
 *
 * @author iBoot
 */
@Getter
public class UserCreatedEvent extends ApplicationEvent {

    private final Long userId;

    public UserCreatedEvent(Object source, Long userId) {
        super(source);
        this.userId = userId;
    }
}
```

**Code example - domain event listener:**

```java
package com.iboot.system.application.listener;

import com.iboot.system.domain.model.event.UserCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * User event listener
 *
 * Listens to user-related domain events and handles follow-up business logic
 *
 * @author iBoot
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserEventListener {

    /**
     * Handle the user-created event
     */
    @EventListener
    public void onUserCreated(UserCreatedEvent event) {
        log.info("User created event, userId: {}", event.getUserId());
        // Possible follow-up actions:
        // 1. Send a welcome email
        // 2. Initialize user data
        // 3. Send notifications
    }
}
```

#### Infrastructure Layer

**Responsibilities:**
- Implement repository interfaces
- Persist data
- Call external services
- Provide technical support

**Components:**
- Repository Implementation
- Mapper/DAO
- PO/DO
- External service clients

**Code example - UserRepositoryImpl:**

```java
package com.iboot.system.infrastructure.repository;

import com.iboot.system.domain.model.entity.User;
import com.iboot.system.domain.model.vo.UserProfile;
import com.iboot.system.domain.repository.UserRepository;
import com.iboot.system.infrastructure.persistence.mapper.UserMapper;
import com.iboot.system.infrastructure.persistence.po.UserPO;
import com.github.pagehelper.PageHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * User repository implementation
 *
 * Implements UserRepository and handles persistence of the user entity
 *
 * @author iBoot
 */
@Repository
@RequiredArgsConstructor
public class UserRepositoryImpl implements UserRepository {

    private final UserMapper userMapper;

    @Override
    public Optional<User> findById(Long id) {
        UserPO po = userMapper.selectById(id);
        return Optional.ofNullable(convertToDomain(po));
    }

    @Override
    public Optional<User> findByUsername(String username) {
        UserPO po = userMapper.selectByUsername(username);
        return Optional.ofNullable(convertToDomain(po));
    }

    @Override
    public boolean existsByUsername(String username) {
        return userMapper.countByUsername(username) > 0;
    }

    @Override
    public void save(User user) {
        if (user.getId() == null) {
            // Insert
            UserPO po = convertToPO(user);
            userMapper.insert(po);
            // Backfill the ID
            user = reflectId(po.getId());
        } else {
            // Update
            userMapper.update(convertToPO(user));
        }
    }

    @Override
    public void deleteById(Long id) {
        userMapper.deleteById(id);
    }

    @Override
    public org.springframework.data.domain.Page<User> findAll(int pageNum, int pageSize) {
        PageHelper.startPage(pageNum, pageSize);
        List<UserPO> pos = userMapper.selectAll();
        com.github.pagehelper.Page<UserPO> page = (com.github.pagehelper.Page<UserPO>) pos;

        List<User> users = page.getResult().stream()
            .map(this::convertToDomain)
            .toList();

        return new org.springframework.data.domain.PageImpl<>(
            users,
            org.springframework.data.domain.PageRequest.of(pageNum - 1, pageSize),
            page.getTotal()
        );
    }

    @Override
    public List<User> findByRoleId(Long roleId) {
        List<UserPO> pos = userMapper.selectByRoleId(roleId);
        return pos.stream().map(this::convertToDomain).toList();
    }

    /**
     * PO to Domain
     */
    private User convertToDomain(UserPO po) {
        if (po == null) {
            return null;
        }
        User user = new User();
        user.setId(po.getId());
        user.setProfile(new UserProfile(po.getUsername(), po.getNickname(), po.getEmail(), po.getPhone()));
        user.setPassword(po.getPassword());
        user.setDeptId(po.getDeptId());
        user.setStatus(po.getStatus());
        user.setCreateTime(po.getCreateTime());
        user.setUpdateTime(po.getUpdateTime());
        user.setDeleted(po.getDeleted());
        return user;
    }

    /**
     * Domain to PO
     */
    private UserPO convertToPO(User user) {
        if (user == null) {
            return null;
        }
        UserPO po = new UserPO();
        po.setId(user.getId());
        po.setUsername(user.getProfile().getUsername());
        po.setNickname(user.getProfile().getNickname());
        po.setEmail(user.getProfile().getEmail());
        po.setPhone(user.getProfile().getPhone());
        po.setPassword(user.getPassword());
        po.setDeptId(user.getDeptId());
        po.setStatus(user.getStatus());
        po.setDeleted(user.isDeleted());
        return po;
    }
}
```

**Code example - UserPO:**

```java
package com.iboot.system.infrastructure.persistence.po;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * User persistence object
 *
 * Maps to the database table: sys_user
 *
 * @author iBoot
 */
@Data
public class UserPO {

    /**
     * User ID (auto-increment primary key)
     */
    private Long id;

    /**
     * Username
     */
    private String username;

    /**
     * Password (stored encrypted)
     */
    private String password;

    /**
     * Nickname
     */
    private String nickname;

    /**
     * Email
     */
    private String email;

    /**
     * Phone
     */
    private String phone;

    /**
     * Department ID
     */
    private Long deptId;

    /**
     * Status 0-disabled 1-normal
     */
    private Integer status;

    /**
     * Creation time
     */
    private LocalDateTime createTime;

    /**
     * Update time
     */
    private LocalDateTime updateTime;

    /**
     * Logical delete flag 0-not deleted 1-deleted
     */
    private Integer deleted;
}
```

### 3.5 Package Organization

**Package structure (system domain):**

```
com.iboot.system
├── application/                 # Application layer: use-case orchestration, transaction boundaries
│   ├── service/                 # Users, roles, menus, departments, dictionaries, parameters, statistics
│   ├── dto/                     # Application DTOs and command objects
│   └── event/                   # Application event listeners
├── domain/                      # Domain layer: no external framework dependencies
│   ├── model/entity/            # Entities
│   ├── model/vo/                # Value objects
│   ├── repository/              # Repository interfaces
│   ├── service/                 # Domain services
│   └── event/                   # Domain events
├── infrastructure/              # Infrastructure layer
│   ├── persistence/mapper/      # MyBatis Mappers
│   ├── persistence/po/          # Persistence objects
│   ├── persistence/converter/   # Object conversion
│   ├── repository/              # Repository implementations
│   ├── security/                # JWK verification, sessions and access-denied handling
│   ├── cache/                   # Two-level cache
│   ├── external/                # External service clients
│   └── config/                  # MyBatis, Redis, Swagger and other configuration
├── interfaces/                  # Interfaces layer
│   ├── controller/system/       # Users, roles, menus, departments, dictionaries, parameters, statistics
│   ├── dto/                     # Request/response DTOs
│   └── vo/                      # View objects
└── common/                      # Exceptions, constants, enums, utilities and global configuration
```

Files, messages, jobs, approvals, monitoring and authentication are independent modules, each following
the same four layers; this tree describes only the system domain. The full module and port list is in
§3.6 and [23 Microservice Foundation Guide §8.1](./23-microservice-foundation-guide.md).

**Module dependency direction:**

```
┌────────────────────────────────────────────────────────────┐
│                     Dependency direction                   │
│                                                           │
│   interfaces ──────► application ──────► domain           │
│       │                   │                  ▲             │
│       │                   │                  │             │
│       ▼                   ▼                  │             │
│   infrastructure ───────────────────────────┘             │
│                                                           │
│   Notes:                                                  │
│   - domain depends on no external layer (pure domain)     │
│   - application depends on domain and repository interfaces│
│   - infrastructure implements repository interfaces defined by domain │
│   - interfaces calls application                          │
└────────────────────────────────────────────────────────────┘
```

## Project Structure

### 3.6 Backend Project Structure (iboot-system)

```
iboot-system/
├── src/main/java/com/iboot/system/
│   ├── application/             # Application layer
│   │   ├── service/             # Application services
│   │   │   ├── UserService.java
│   │   │   ├── RoleService.java
│   │   │   ├── MenuService.java
│   │   │   └── ...
│   │   └── dto/                 # Application DTOs
│   ├── domain/                  # Domain layer
│   │   ├── model/               # Domain model
│   │   │   └── system/          # System domain
│   │   │       ├── entity/      # Entities
│   │   │       │   ├── User.java
│   │   │       │   ├── Role.java
│   │   │       │   └── Menu.java
│   │   │       └── vo/          # Value objects
│   │   ├── repository/          # Repository interfaces
│   │   │   ├── UserRepository.java
│   │   │   ├── RoleRepository.java
│   │   │   └── MenuRepository.java
│   │   └── service/             # Domain services
│   ├── infrastructure/          # Infrastructure layer
│   │   ├── persistence/         # Persistence
│   │   │   ├── mapper/          # MyBatis Mappers
│   │   │   │   ├── UserMapper.java
│   │   │   │   ├── RoleMapper.java
│   │   │   │   └── ...
│   │   │   └── po/              # Persistence objects
│   │   │       ├── UserPO.java
│   │   │       ├── RolePO.java
│   │   │       └── ...
│   │   ├── repository/          # Repository implementations
│   │   │   ├── UserRepositoryImpl.java
│   │   │   └── ...
│   │   └── security/            # Security implementation
│   ├── interfaces/              # Interfaces layer
│   │   ├── controller/          # Controllers
│   │   │   ├── UserController.java
│   │   │   ├── RoleController.java
│   │   │   └── ...
│   │   └── dto/                 # Request/response DTOs
│   └── common/                  # Shared components
│       ├── util/                # Utilities
│       ├── exception/           # Exception handling
│       └── constant/            # Constants
├── src/main/resources/
│   ├── mapper/                  # MyBatis XML
│   ├── application.yml          # Application configuration
│   └── (no db/migration)        # Migrations are centralized in iboot-db-init
└── pom.xml                      # Maven configuration
```

### 3.6.1 AI Service Structure (iboot-ai)

```
iboot-ai/
├── src/main/java/com/iboot/ai/
│   ├── application/             # Chat, quota, knowledge base, agent runs and confirmations, skill and MCP governance, graph sync and queries
│   ├── domain/                  # Knowledge-base, agent, skill, MCP and graph domain models
│   ├── infrastructure/          # Models, Redis, MySQL, ES, Silo, Neo4j, OCR, tool proxy, authorization, metrics
│   └── interfaces/              # SSE / RAG / knowledge base / agent / skill / MCP / graph controllers, DTOs, exception mapping
├── src/main/resources/
│   ├── application.yml          # Model, Redis, MySQL, ES, Silo, RAG/OCR configuration
│   └── (no db/migration)        # Migrations are centralized in iboot-db-init
└── pom.xml
```

`iboot-ai` also follows the four-layer structure. Chat sessions and quotas use Redis; the 1.2 knowledge
base uses the `ai_*` tables in the shared `iboot` database, the ES index `iboot-kb-chunk-v1` and the
Silo bucket `iboot-ai`; the 1.4 graph uses Neo4j (`graph` profile, disabled by default), and
synchronization reads organization data from the system service with the caller's token. RAG retrieval
fuses BM25/kNN in the application layer and applies the same permission filter before both retrieval
paths. The skill library lives in `domain/skill`, `application/service/skill` and `infrastructure/skill`:
at run time only the skill body is appended to the system prompt, built-in skills come from the
classpath, and user skills are stored in `ai_skill`. The MCP client lives in `domain/mcp`,
`application/service/mcp` and `infrastructure/tool/mcp`: administrators register servers, tools are
discovered dynamically, only allowed tools are registered, and every tool defaults to a write.


The 1.3 agent orchestration lives in `infrastructure/agent` and `infrastructure/tool`: the runtime
(AgentScope) exposes only normalized events, tools proxy system-service APIs through `AdminApiClient`
with the caller's token, and writes are controlled by the two-step confirmation in `AgentRunService`.
Identity is passed explicitly through `RuntimeContext`, not through the request thread.

### 3.6.2 Shared Kernel and Gateway (iboot-kernel / iboot-gateway)

```
iboot-kernel/                       # Library module, not deployed independently
├── src/main/java/com/iboot/kernel/
│   ├── web/                        # Result / PageResult / BusinessException / GlobalExceptionHandler / I18nUtil
│   ├── security/                   # JwtTokenUtil, resource-server filter, SecurityUtils, allow-list, 401/403 handlers
│   └── logging/                    # @Log, LogAspect, OperateLog, async JdbcTemplate writer
└── src/main/resources/META-INF/spring/...AutoConfiguration.imports
```

```
iboot-gateway/                      # WebFlux, deployed independently, port 8088
├── src/main/java/com/iboot/gateway/
│   ├── GatewayApplication.java
│   └── support/                    # TraceId echo, unified failure response
└── src/main/resources/             # application.yml (routes, CORS, tracing) + nacos/local profile
```

The topology and ports of the 16 Maven modules, plus three external components:

| Module | Port | Responsibility |
|---|---|---|
| `iboot-kernel` | — | Shared kernel library: unified responses, authorization filter, audit writes; no process |
| `iboot-service-authz` | — | Service-to-service authorization library: extracts SPIFFE/CN identity from the mTLS certificate, decides by path rule and can call OPA; no process |
| `iboot-logging` | — | Shared Logback appender: structured logs buffered through Kafka; no process |
| `iboot-sentinel` | — | Governance metrics bridge: MetricExtension → Micrometer; no process |
| `iboot-db-init` | — | Database creation and centralized Flyway migrations; exits after running |
| `iboot-cli` | — | Developer command-line tool; not deployed with services |
| `iboot-gateway` | 8088 | Unified entry, routing, CORS, TraceID echo |
| `iboot-system` | 8080 | Users, roles, menus, departments, posts, dictionaries, configuration, statistics |
| `iboot-ai` | 8081 | Chat, knowledge-base RAG, agents, skill library, MCP client, knowledge graph |
| `iboot-file` | 8082 | File upload/download, preview, storage SPI |
| `iboot-auth` | 8083 | OAuth2 / OIDC authorization server, login / logout / registration |
| `iboot-notify` | 8084 | Messages, announcements, notification delivery, SSE, content search |
| `iboot-job` | 8085 | Quartz scheduling, data backup and restore |
| `iboot-workflow` | 8086 | Approval workflows (Flowable) |
| `iboot-monitor` | 8087 | Operation / login / runtime logs, online sessions, resource checks |
| `iboot-ops` | 8089 | Spring Boot Admin operations console |
| `nacos` | 8848/8849 (HTTPS)/9848 (gRPC TLS) | Registry/configuration center; console on 8849, reachable from the portal's "Microservice Governance" |
| `sentinel-dashboard` | 8858 | Sentinel governance console; Nacos is the authoritative rule source |
| `opa` | 8181 | Service-to-service authorization decisions; joins only the `app` network and is not published outside the host |

SPIRE Server/Agent is provided by the `spire` profile; `dev-init.sh` and `docker-deploy.sh` start it by
default and issue SVIDs to the ten services (in full Compose mode, per-service sidecars write to named
volumes). `IBOOT_SVID_ENABLED=false` falls back to mkcert. SVIDs are refreshed before expiry by
`scripts/svid-refresh-schedule.sh`; monitoring is in `docs/zh/27` §28.

The portal's "Microservice Governance" menu provides entries to the Nacos and Sentinel consoles: entry
cards open in a new tab, showing credentials during development and only the account and password source
in production; Druid/Swagger/SBA open through the portal's same-origin proxy, where Druid selects a
module on the entry page and Swagger aggregates API documentation for the seven business modules.

`iboot-kernel`, `iboot-service-authz`, `iboot-logging` and `iboot-sentinel` are shared by business
services as Maven dependencies and produce no process; `iboot-db-init` is a one-off task that exits after
running, and `iboot-cli` is an independent developer command-line tool.

`iboot-file` owns writes to the `sys_file` table (its structure is managed by `iboot-db-init`) and
read-only shares the qualified names `sys_config` / `sys_dict_data` / `sys_user` in the shared database;
data scope is obtained through the system service `/api/auth/scope`; the legacy admin-side
implementation is deleted, and rollback goes through `git revert`. See
[23 Microservice Foundation Guide §11](./23-microservice-foundation-guide.md).

`iboot-auth` is the OAuth2 / OIDC authorization server: it provides the authorization code + PKCE flow,
standard endpoints (`/oauth2/**`, `/.well-known/**`, `/connect/**`) and the login page to browsers, and a
JWK public key set to resource servers. It has **no schema of its own**: during the transition it reads
users, roles, menus and system parameters directly from the shared database, with writes limited to last
login information, registered users and login logs. `/api/auth/scope` is **not** in the auth service —
it returns data scope, belongs to the system domain, and moved with `iboot-system`.

Resource servers verify signatures with the public key and read token claims directly; `login_tokens:<jti>`
in shared Redis only serves revocation and the online list, so logged-in users are unaffected when the
auth service is down. The legacy username/password login endpoint was removed with the protocol switch;
`/api/auth/logout` (revoke session) and `/api/auth/register` (self-registration) are retained.
Remaining work and acceptance are in [ROADMAP §6 Security Native](../../ROADMAP.md) (Chinese) and
[23 Microservice Foundation Guide §11](./23-microservice-foundation-guide.md).

`iboot-notify` carries the message center, announcements and message templates, multi-channel
notification delivery, SSE real-time push and content search (`/api/message/**`, `/api/notice/**`,
`/api/notification/**`, `/api/push/**`, `/api/search`). It owns six message and notification tables
(structure managed by `iboot-db-init`) and read-only shares the system domain's `sys_user` / `sys_config` /
`sys_dict_data`. Approval submission triggers notifications through the internal endpoint
`POST /internal/notifications`, and failures do not block approval; delivery retries and index
reconciliation run on the service's in-process schedule. The legacy admin-side implementation is deleted,
leaving only contracts such as `NotificationPort`. See
[23 Microservice Foundation Guide §11.7](./23-microservice-foundation-guide.md).

`iboot-kernel` components are registered through auto-configuration, so host component scanning does not
need to cover `com.iboot.kernel`; see [23 Microservice Foundation Guide §10](./23-microservice-foundation-guide.md).
All eight business services depend on it and no longer copy authorization and response structures.

### 3.7 Frontend Project Structure (iboot-portal)

```
iboot-portal/
├── src/
│   ├── api/                     # API wrappers
│   │   ├── user.ts
│   │   ├── role.ts
│   │   └── ...
│   ├── components/              # Shared components
│   │   ├── common/              # Base components
│   │   └── business/            # Business components
│   ├── composables/             # Composables
│   ├── directives/              # Custom directives
│   ├── router/                  # Router configuration
│   │   └── index.ts
│   ├── stores/                  # Pinia state management
│   │   ├── user.ts
│   │   ├── permission.ts
│   │   └── dict.ts
│   ├── types/                   # TypeScript types
│   ├── utils/                   # Utility functions
│   │   ├── request.ts           # HTTP wrapper
│   │   └── ...
│   ├── views/                   # Page components
│   │   ├── LoginView.vue        # Login page
│   │   ├── DashboardView.vue    # Dashboard
│   │   ├── system/              # System management
│   │   └── ...
│   ├── App.vue                  # Root component
│   └── main.ts                  # Entry file
├── public/                      # Static assets
├── vite.config.ts               # Vite configuration
├── package.json                 # Dependency configuration
└── tsconfig.json                # TypeScript configuration
```

## Core Components

### 3.8 Authentication and Authorization

#### Authentication Flow

Browsers use OAuth2 authorization code + PKCE, with authentication handled by the independent `iboot-auth`:

1. The portal detects no login and redirects to `/oauth2/authorize` with `code_challenge` and `state`.
2. `iboot-auth` shows the login page; after credentials are submitted, it validates the password, failure count and lock state.
3. On success, it redirects back to the portal with a one-time authorization code.
4. The portal calls `/oauth2/token` with the authorization code and `code_verifier` to obtain an access token.
5. Resource servers verify signatures with the `iboot-auth` JWK public key and check the session and revocation state in shared Redis.
6. Sessions renew with a sliding window; public clients have no refresh token, and a 401 means the session is invalid and the user must log in again.

#### Authorization Flow

```
┌─────────┐     ┌─────────┐     ┌─────────┐     ┌─────────┐
│  User   │     │ Frontend│     │ Backend │     │  Spring │
     │               │               │        Security    │
     │  1.Request    │               │               │
     │──────────────►│               │               │
     │               │               │               │
     │               │2.Carry Token  │               │
     │               │──────────────►│               │
     │               │               │               │
     │               │               │JWK verify +   │
     │               │               │session check  │
     │               │               │──────────────►│
     │               │               │               │
     │               │               │4.Set SecurityContext │
     │               │               │◄──────────────│
     │               │               │               │
     │               │               │5.@PreAuthorize│
     │               │               │  permission check │
     │               │               │               │
     │               │  6.Return      │               │
     │               │◄──────────────│               │
     │◄──────────────│               │               │
```

### 3.9 Request Processing Flow

```
Browser request
    │
    ▼
┌─────────────────┐
│  Nginx reverse proxy │
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│ Spring Security │  ← JWK signature filter
│   Filters       │  ← permission checks
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│   Controller    │  ← parameter validation (@Valid)
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│ ApplicationSvc  │  ← transaction management (@Transactional)
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│   Domain Model  │  ← business logic
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│  Repository     │  ← data access
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│     Mapper      │  ← SQL execution
└────────┬────────┘
         │
         ▼
┌─────────────────┐
│     MySQL       │
└─────────────────┘
```

## Data Flow Design

### 3.10 Data Flow

```
┌─────────────┐     ┌─────────────┐     ┌─────────────┐
│  Request    │────►│   DTO       │────►│   Entity    │
│  (JSON)     │     │(interfaces) │     │ (domain)    │
└─────────────┘     └─────────────┘     └─────────────┘
                                               │
                                               ▼
┌─────────────┐     ┌─────────────┐     ┌─────────────┐
│  Response   │◄────│   DTO       │◄────│    PO       │
│  (JSON)     │     │(interfaces) │     │(infrastructure)│
└─────────────┘     └─────────────┘     └─────────────┘
```

### 3.11 Object Conversion

| Object type | Layer | Purpose |
|----------|--------|------|
| Request/Response DTO | Interfaces | Frontend interaction data |
| Application DTO | Application | Passed between application services |
| Entity | Domain | Domain model |
| PO (Persistent Object) | Infrastructure | Database mapping |

## Permission Model

### 3.12 RBAC Permission Model

```
┌──────────────┐
│    User      │
│   (User)     │
└──────┬───────┘
       │
       │ 1:N
       ▼
┌──────────────┐     N:N     ┌──────────────┐
│    Role      │◄───────────►│    Menu      │
│   (Role)     │             │   (Menu)     │
└──────┬───────┘             └──────────────┘
       │
       │ N:M
       ▼
┌──────────────┐
│   Department │
│   (Dept)     │
└──────────────┘
```

### 3.13 Permission Table Structure

| Table | Description | Key fields |
|------|------|----------|
| sys_user | Users | id, username, password, dept_id, status |
| sys_role | Roles | id, role_code, role_name, data_scope |
| sys_menu | Menus | id, parent_id, name, path, permission |
| sys_dept | Departments | id, parent_id, dept_code, dept_name |
| sys_user_role | User-role links | user_id, role_id |
| sys_role_menu | Role-menu links | role_id, menu_id |
| sys_role_dept | Role-department links | role_id, dept_id |

### 3.14 Data Scope Ranges

| Scope | Description |
|------|------|
| All | Can view all data |
| Custom | Can view data for specified departments |
| Own department | Can view only own department data |
| Own department and below | Can view own department and subordinate department data |
| Self only | Can view only own data |

## Cache Architecture

### 3.15 Two-Level Cache Architecture

```
┌───────────────────────────────────────────┐
│            Application layer              │
│  ┌─────────────────────────────────────┐ │
│  │         TwoLevelCache               │ │
│  │  ┌─────────────┐   ┌─────────────┐  │ │
│  │  │  L1 Cache   │   │  L2 Cache   │  │ │
│  │  │  (Caffeine) │◄─►│   (Redis)   │  │ │
│  │  └─────────────┘   └─────────────┘  │ │
│  └─────────────────────────────────────┘ │
└───────────────────────────────────────────┘
              │                   │
              │                   │ Pub/Sub
              │                   │ (invalidation)
              ▼                   ▼
┌───────────────────────────────────────────┐
│              Data sources                 │
│         MySQL / External API              │
└───────────────────────────────────────────┘
```

### 3.16 Cache Strategies

| Strategy | Description | Use case |
|------|------|----------|
| Cache-Aside | Read the cache first; on a miss, read the database and backfill | Read-heavy, write-light |
| Write-Through | Write the cache and the database together | Strong consistency |
| Write-Behind | Write the cache first, then the database asynchronously | High-concurrency writes |
| Eviction | TTL, LRU, LFU | Memory control |

## Logging and Monitoring

### 3.17 Logging Architecture

```
┌─────────────┐     ┌─────────────┐     ┌─────────────┐     ┌─────────────┐
│ App logs    │     │   Kafka     │     │  Logstash   │     │Elasticsearch│
│ (KafkaAppender)│──►│ (24h buffer)│────►│  (parse)    │────►│   (store)   │
└─────────────┘     └─────────────┘     └─────────────┘     └──────┬──────┘
                                                                   │
                                                            ┌──────▼──────┐
                                                            │   Kibana    │
                                                            │   (display) │
                                                            └─────────────┘
```

### 3.18 Monitoring Metrics

```
┌─────────────┐
│ App metrics │
│ (Micrometer)│
└──────┬──────┘
       │
       ▼
┌─────────────┐     ┌─────────────┐
│ Prometheus  │────►│   Grafana   │
│  (scrape)   │     │  (display)  │
└─────────────┘     └─────────────┘
```

### 3.19 Metric Categories

| Category | Example metrics |
|------|----------|
| JVM metrics | jvm_memory_used_bytes, jvm_gc_pause_seconds |
| System metrics | process_cpu_seconds_total, system_cpu_count |
| HTTP metrics | http_server_requests_seconds |
| Business metrics | user_login_success_total, user_online_count |
| Cache metrics | cache_hit_rate_percent |
| Database metrics | db_connection_active, db_connection_idle |
| AI metrics | iboot_ai_tokens_total, iboot_ai_first_token_seconds, iboot_ai_quota_rejected_total |

## Related Documentation

### 3.20 Further Reading

- **[11 Observability](./11-observability.md)** - Complete monitoring, logging and alerting design, including:
  - Monitoring architecture (Prometheus + Thanos + Grafana)
  - Metrics (Micrometer + Actuator)
  - Logging (Logback + ELK Stack)
  - Alerting (Alertmanager)
  - Grafana dashboards
  - Thanos long-term storage

- **[12 Two-Level Cache Design](./12-two-level-cache.md)** - Complete two-level cache design, including:
  - Cache architecture (L1 Caffeine + L2 Redis)
  - Core components (TwoLevelCacheManager, TwoLevelCache)
  - Cache strategies and annotations (@Cacheable, @CacheEvict, @CachePut)
  - Distributed cache consistency (Redis Pub/Sub)
  - Cache usage guide and performance optimization
