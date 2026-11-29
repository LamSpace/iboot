# SSE Push Integration

> Language: [English](./15-sse-push.md) · [中文](../zh/15-SSE 推送集成.md)

> **Service ownership (phase 2)**: `/api/push/**` moved with the message center to `iboot-notify`
> (8084); the gateway's `notify-sse` route keeps `response-timeout: -1` and `connect-timeout: 2000`.
> The frontend still accesses only the gateway `/api/push/connect`; the server addresses in the
> examples below refer to the gateway (8088). Migration and rollback steps are in
> [23 Microservice Foundation Guide §11.7](./23-microservice-foundation-guide.md).

## 1. SSE Push Overview

### 1.1 What Is SSE

SSE (Server-Sent Events) is an HTTP-based server push technology that lets a server send real-time
updates to clients. It uses the `text/event-stream` format over a long-lived connection for one-way
server-to-client data transfer.

### 1.2 Why SSE

In iBoot we chose SSE instead of WebSocket for message push for these reasons:

| Comparison | SSE | WebSocket |
|--------|-----|-----------|
| Protocol | HTTP | Separate protocol |
| Direction | One-way (server→client) | Bidirectional |
| Data format | Text (JSON supported) | Binary/text |
| Connection setup | Simple HTTP request | Requires a handshake |
| Firewall traversal | Easy (standard HTTP port) | May need special configuration |
| Reconnection | Native support | Must be implemented manually |
| Best for | Message push, real-time notifications | Real-time chat, online games |

### 1.3 Features

- **Real-time message push**: new messages are pushed to clients immediately
- **Message read notifications**: read status synchronized across clients
- **Online presence**: real-time count of online users
- **Heartbeat keepalive**: automatic heartbeats keep the connection active
- **Reconnection**: automatic client reconnection
- **Cluster support**: multi-instance broadcast through Redis Pub/Sub

---

## 2. Architecture Design

### 2.1 Overall Architecture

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
│                      API Gateway / Filter                        │
│  ┌─────────────────────────────────────────────────────────┐    │
│  │           JwtAuthenticationFilter                       │    │
│  │  - Allow-list check                                     │    │
│  │  - Token parsing (Header/URL parameter)                 │    │
│  │  - Redis session validation                             │    │
│  │  - Set Authentication (loginUser as Principal)          │    │
│  └─────────────────────────────────────────────────────────┘    │
└─────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────────┐
│                        Spring Boot App                           │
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
│    iboot:push:events    │ │  - History queries     │ │  - Push success rate │
│  - Cluster broadcast │ │                  │ │                  │
└──────────────────┘ └──────────────────┘ └──────────────────┘
```

### 2.2 Core Components

| Component | Responsibility |
|------|------|
| `PushEndpoint` | SSE connection entry, handles `/api/push/connect` and `/api/push/status` |
| `SseEmitterManager` | Manages all SSE connections (pool, send, disconnect) |
| `PushEventService` | Push event service supporting unicast, multicast and broadcast |
| `RedisPushEventBroadcaster` | Redis cluster event broadcaster |
| `MessagePushListener` | Listens to business events and triggers pushes |
| `PushProperties` | Push configuration properties |
| `PushEvent` | Push event data model (CloudEvents-compatible) |

### 2.3 Data Flow Design

```
User A sends a message to user B
        │
        ▼
┌───────────────────┐
│ MessageController │
└───────────────────┘
        │
        ▼
┌───────────────────────────┐
│ MessageApplicationService │
│  - Save the message to the database │
└───────────────────────────┘
        │
        ▼
┌───────────────────────────┐
│ ApplicationEventPublisher │
│  Publish MessageSentEvent │
└───────────────────────────┘
        │
        ▼
┌───────────────────────────┐
│  MessagePushListener      │
│  @TransactionalEventListener│
│  - Receives the message-sent event │
└───────────────────────────┘
        │
        ▼
┌───────────────────────────┐
│   PushEventService        │
│  - Build the PushEvent    │
│  - Call sendToUser()      │
└───────────────────────────┘
        │
        ▼
┌───────────────────────────┐
│   SseEmitterManager       │
│  - Find user B's connection │
│  - Send the SSE message   │
└───────────────────────────┘
        │
        ▼
┌───────────────────────────┐
│   User B's browser        │
│  - Receives the new message push │
│  - Updates the notification bell badge │
└───────────────────────────┘
```

### 2.4 Authentication

Because the browser's native `EventSource` cannot set custom headers, we authenticate by **passing the
token as a URL parameter**:

```typescript
// Frontend SSE client connection
const token = useUserStore().token;
const url = `${BASE_URL}/api/push/connect?t=${token}`;
const eventSource = new EventSource(url);
```

The backend `JwtAuthenticationFilter` extracts the token from URL parameters:

```java
// Prefer the Authorization header
String bearerToken = request.getHeader("Authorization");
// Otherwise read the URL parameter (both "token" and "t" are supported)
String tokenParam = request.getParameter("token");
String shortTokenParam = request.getParameter("t");
```

---

## 3. Backend Implementation

### 3.1 Core Classes

#### 3.1.1 PushEvent - Push Event Model

```java
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class PushEvent {
    /**
     * Event ID
     */
    private String id;

    /**
     * Event type (e.g. com.iboot.push.new.message, com.iboot.push.message.read, com.iboot.push.system.notification)
     */
    private String type;

    /**
     * Event source (e.g. /message, /system)
     */
    private String source;

    /**
     * Event time (ISO-8601)
     */
    private String time;

    /**
     * Data content type
     */
    private String dataContentType = "application/json";

    /**
     * Data payload (may be any object)
     */
    private Object data;

    /**
     * Target user ID (required for unicast, may be empty for broadcast)
     */
    private Long targetUserId;
}
```

#### 3.1.2 SseEmitterManager - SSE Connection Manager

```java
@Component
@Slf4j
@RequiredArgsConstructor
public class SseEmitterManager {

    // Store each user's SSE connection
    private final ConcurrentHashMap<Long, SseEmitter> emitters = new ConcurrentHashMap<>();

    private final PushProperties pushProperties;
    private final PushMetrics pushMetrics;

    /**
     * Establish a connection
     */
    public SseEmitter connect(Long userId) {
        // Close any existing connection first
        disconnect(userId);

        // Create a new SseEmitter
        SseEmitter emitter = new SseEmitter(pushProperties.getSse().getTimeout());
        emitters.put(userId, emitter);

        // Update the connection-count metric
        pushMetrics.updatePushConnectionCount(emitters.size());

        // Set callbacks
        emitter.onCompletion(() -> disconnect(userId));
        emitter.onTimeout(() -> disconnect(userId));
        emitter.onError(ex -> {
            log.error("SSE connection error: userId={}", userId, ex);
            disconnect(userId);
        });

        // Send the initial connection-established message
        try {
            emitter.send(SseEmitter.event()
                .id("connected")
                .name("connected")
                .data("connected"));
        } catch (IOException e) {
            log.error("Failed to send the connection-established message", e);
        }

        return emitter;
    }

    /**
     * Send a message to a specific user (unicast)
     */
    public boolean sendToUser(Long userId, PushEvent event) {
        SseEmitter emitter = emitters.get(userId);
        if (emitter == null) {
            log.debug("User is offline: userId={}", userId);
            return false;
        }

        try {
            emitter.send(SseEmitter.event()
                .id(event.getId())
                .name(event.getType())
                .data(event));
            return true;
        } catch (IOException e) {
            log.error("Failed to send message: userId={}, eventId={}", userId, event.getId(), e);
            disconnect(userId);
            return false;
        }
    }

    /**
     * Broadcast a message to all online users
     */
    public int broadcast(PushEvent event) {
        List<Long> disconnectedUsers = new ArrayList<>();
        int successCount = 0;

        for (Map.Entry<Long, SseEmitter> entry : emitters.entrySet()) {
            Long userId = entry.getKey();
            SseEmitter emitter = entry.getValue();

            try {
                emitter.send(SseEmitter.event()
                    .id(event.getId())
                    .name(event.getType())
                    .data(event));
                successCount++;
            } catch (IOException e) {
                log.error("Broadcast failed: userId={}", userId, e);
                disconnectedUsers.add(userId);
            }
        }

        // Clean up disconnected connections
        disconnectedUsers.forEach(this::disconnect);
        return successCount;
    }

    /**
     * Disconnect
     */
    public void disconnect(Long userId) {
        SseEmitter emitter = emitters.remove(userId);
        if (emitter != null) {
            emitter.complete();
            log.info("SSE connection closed: userId={}", userId);
        }
    }

    /**
     * Get the online user list
     */
    public Set<Long> getOnlineUsers() {
        return emitters.keySet();
    }
}
```

#### 3.1.3 PushEndpoint - SSE Endpoint

```java
@RestController
@RequestMapping("/api/push")
@RequiredArgsConstructor
@Slf4j
public class PushEndpoint {

    private final SseEmitterManager emitterManager;
    private final PushMetrics pushMetrics;

    /**
     * Establish an SSE connection
     */
    @GetMapping("/connect")
    public SseEmitter connect() {
        Long userId = SecurityUtils.getCurrentUserId();
        log.info("User requests an SSE connection: userId={}", userId);

        SseEmitter emitter = emitterManager.connect(userId);
        pushMetrics.updatePushConnectionCount(emitters.size());

        return emitter;
    }

    /**
     * Get online status
     */
    @GetMapping("/status")
    public Result<Map<String, Object>> getOnlineStatus() {
        Set<Long> onlineUsers = emitterManager.getOnlineUsers();
        Map<String, Object> status = new HashMap<>();
        status.put("totalOnline", onlineUsers.size());
        status.put("online", onlineUsers.contains(SecurityUtils.getCurrentUserId()));
        return Result.success(status);
    }
}
```

#### 3.1.4 PushEventService - Push Event Service

```java
@Service
@Slf4j
@RequiredArgsConstructor
public class PushEventService {

    private final SseEmitterManager emitterManager;
    private final RedisPushEventBroadcaster redisBroadcaster;
    private final PushProperties pushProperties;
    private final PushMetrics pushMetrics;

    /**
     * Send a message to a specific user
     */
    public void sendToUser(Long userId, PushEvent event) {
        boolean success = emitterManager.sendToUser(userId, event);

        // In cluster mode, broadcast through Redis when the user is not online
        if (!success && pushProperties.getBroadcaster() == PushProperties.BroadcasterType.REDIS) {
            redisBroadcaster.broadcast(event);
        }

        // Update metrics
        if (success) {
            pushMetrics.recordPushEventSent();
        } else {
            pushMetrics.recordPushEventFailed();
        }
    }

    /**
     * Send a message to multiple users
     */
    public void sendToUsers(List<Long> userIds, PushEvent event) {
        for (Long userId : userIds) {
            sendToUser(userId, event);
        }
    }

    /**
     * Broadcast a message to all users
     */
    public void broadcast(PushEvent event) {
        int successCount = emitterManager.broadcast(event);
        log.info("Broadcast: type={}, successes={}", event.getType(), successCount);
    }
}
```

#### 3.1.5 RedisPushEventBroadcaster - Redis Cluster Broadcast

```java
@Component
@Slf4j
@RequiredArgsConstructor
public class RedisPushEventBroadcaster implements MessageListener {

    private final RedisTemplate<String, Object> redisTemplate;
    private final PushProperties pushProperties;
    private final SseEmitterManager emitterManager;

    // Current instance ID (prevents loops)
    private final String instanceId = UUID.randomUUID().toString();

    /**
     * Broadcast an event to Redis
     */
    public void broadcast(PushEvent event) {
        String channel = pushProperties.getRedis().getChannel();
        Map<String, Object> message = new HashMap<>();
        message.put("instanceId", instanceId);
        message.put("event", event);

        redisTemplate.convertAndSend(channel, message);
        log.debug("Broadcast event to Redis: channel={}, type={}", channel, event.getType());
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            // Deserialize the message
            Map<String, Object> msg = objectMapper.readValue(
                message.getBody(),
                new TypeReference<Map<String, Object>>() {}
            );

            String sourceInstanceId = (String) msg.get("instanceId");

            // Ignore messages from the current instance (prevents loops)
            if (instanceId.equals(sourceInstanceId)) {
                return;
            }

            PushEvent event = objectMapper.convertValue(
                msg.get("event"),
                PushEvent.class
            );

            // Send to the target user
            if (event.getTargetUserId() != null) {
                emitterManager.sendToUser(event.getTargetUserId(), event);
            }

        } catch (Exception e) {
            log.error("Failed to process the Redis push message", e);
        }
    }
}
```

#### 3.1.6 MessagePushListener - Message Push Listener

```java
@Component
@RequiredArgsConstructor
@Slf4j
public class MessagePushListener {

    private final PushEventService pushEventService;

    /**
     * Listen for the message-sent event
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleMessageSentEvent(MessageSentEvent event) {
        Long senderId = event.getSenderId();
        Long recipientId = event.getRecipientId();

        // Build the push event
        PushEvent pushEvent = PushEvent.builder()
            .id(UUID.randomUUID().toString())
            .type("com.iboot.push.new.message")
            .source("/message")
            .time(Instant.now().toString())
            .dataContentType("application/json")
            .data(event.getMessageData())
            .targetUserId(recipientId)
            .build();

        // Push only to the recipient (not back to the sender)
        pushEventService.sendToUser(recipientId, pushEvent);
        log.info("Push new-message notification: sender={}, recipient={}", senderId, recipientId);
    }

    /**
     * Listen for the message-read event
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleMessageReadEvent(MessageReadEvent event) {
        Long readerId = event.getReaderId();
        List<Long> messageIds = event.getMessageIds();

        // Build the read-event data
        Map<String, Object> readData = new HashMap<>();
        readData.put("messageIds", messageIds);
        readData.put("readerId", readerId);
        readData.put("readTime", event.getReadTime());

        // Query the message senders
        List<Long> senderIds = event.getSenderIds();

        // Build the push event
        PushEvent pushEvent = PushEvent.builder()
            .id(UUID.randomUUID().toString())
            .type("com.iboot.push.message.read")
            .source("/message")
            .time(Instant.now().toString())
            .dataContentType("application/json")
            .data(readData)
            .build();

        // Push to all senders
        pushEventService.sendToUsers(senderIds, pushEvent);
        log.info("Push message-read notification: reader={}, senderCount={}", readerId, senderIds.size());
    }
}
```

#### 3.1.7 PushProperties - Push Configuration Properties

```java
@Data
@ConfigurationProperties(prefix = "iboot.push")
@Component
public class PushProperties {

    /**
     * Broadcaster type (LOCAL or REDIS)
     */
    private BroadcasterType broadcaster = BroadcasterType.LOCAL;

    /**
     * Redis configuration
     */
    private RedisConfig redis = new RedisConfig();

    /**
     * SSE configuration
     */
    private SseConfig sse = new SseConfig();

    /**
     * Notification configuration
     */
    private NotificationConfig notification = new NotificationConfig();

    public enum BroadcasterType {
        LOCAL,      // Single-node mode
        REDIS       // Cluster mode
    }

    @Data
    public static class RedisConfig {
        /**
         * Redis channel name
         */
        private String channel = "iboot:push:events";
    }

    @Data
    public static class SseConfig {
        /**
         * SSE connection timeout (milliseconds)
         */
        private long timeout = 300000L; // 5 minutes

        /**
         * Heartbeat interval (milliseconds)
         */
        private int heartbeatInterval = 30000;

        /**
         * Reconnect interval (milliseconds)
         */
        private int reconnectInterval = 5000;
    }

    @Data
    public static class NotificationConfig {
        /**
         * Whether notifications are enabled
         */
        private boolean enabled = true;

        /**
         * Maximum notification retries
         */
        private int maxRetries = 3;
    }
}
```

### 3.2 Push Event Definitions

| Event type | Source | Data format | Description |
|---------|---------|---------|------|
| `com.iboot.push.connection.established` | `/push` | Connection information | Connection confirmation |
| `com.iboot.push.new.message` | `/message` | `MessagePushVO` | New message push |
| `com.iboot.push.message.read` | `/message` | `{messageIds, readerId, readTime}` | Message read notification |
| `com.iboot.push.system.notification` | `/system` | `SystemNotifyVO` | System notification |
| `heartbeat` | `/push` | `ping` | Heartbeat |

### 3.3 Push Modes

#### 3.3.1 Unicast

Send to a single user:

```java
PushEvent event = PushEvent.builder()
    .id(UUID.randomUUID().toString())
    .type("com.iboot.push.new.message")
    .source("/message")
    .time(Instant.now().toString())
    .data(messageData)
    .targetUserId(recipientId)
    .build();

pushEventService.sendToUser(recipientId, event);
```

#### 3.3.2 Multicast

Send to multiple users:

```java
List<Long> userIds = Arrays.asList(1L, 2L, 3L);
PushEvent event = PushEvent.builder()
    .id(UUID.randomUUID().toString())
    .type("com.iboot.push.system.notification")
    .source("/system")
    .time(Instant.now().toString())
    .data(notifyData)
    .build();

pushEventService.sendToUsers(userIds, event);
```

#### 3.3.3 Broadcast

Send to all online users:

```java
PushEvent event = PushEvent.builder()
    .id(UUID.randomUUID().toString())
    .type("system.broadcast")
    .source("/system")
    .time(Instant.now().toString())
    .data(broadcastData)
    .build();

pushEventService.broadcast(event);
```

### 3.4 Redis Cluster Support

When the application runs multiple instances, configure the Redis broadcaster so messages reach users
connected to different instances:

```yaml
iboot:
  push:
    broadcaster: redis  # Set REDIS mode
    redis:
      channel: iboot:push:events  # Redis Pub/Sub channel
```

How it works:
1. User A is connected to instance 1, and user B is connected to instance 2
2. User A sends a message to user B
3. `PushEventService` on instance 1 finds that user B is offline (not on this instance)
4. It broadcasts the event through Redis Pub/Sub
5. Instance 2 receives the event and pushes it to user B

### 3.5 Configuration Details

```yaml
iboot:
  push:
    # Broadcaster type: LOCAL (single node) or REDIS (cluster)
    broadcaster: local

    # Redis configuration (used when broadcaster=redis)
    redis:
      channel: iboot:push:events

    # SSE configuration
    sse:
      # Connection timeout (milliseconds), 5 minutes by default
      timeout: 300000
      # Heartbeat interval (milliseconds), 30 seconds by default
      heartbeat-interval: 30000
      # Recommended reconnect interval (milliseconds); the frontend uses it to schedule reconnection
      reconnect-interval: 5000

    # Notification configuration
    notification:
      # Whether notifications are enabled
      enabled: true
      # Maximum retries
      max-retries: 3
```

---

## 4. Frontend Implementation

### 4.1 SSE Client Wrapper

#### 4.1.1 eventsource.ts - SSE Client

```typescript
import { EventSourcePolyfill } from 'event-source-polyfill'
import { useUserStore } from '@/stores/user'
import { BASE_URL } from '@/utils/request'

export interface PushMessage {
  id: string
  type: string
  source: string
  time: string
  data: any
}

export interface PushEventMap {
  heartbeat: 'ping'
  'com.iboot.push.connection.established': { userId: number; connectedAt: string }
  'com.iboot.push.new.message': MessagePushVO
  'com.iboot.push.message.read': { messageIds: number[]; readerId: number; readTime: string }
  'com.iboot.push.system.notification': SystemNotifyVO
}

class PushClientClass {
  private eventSource: EventSourcePolyfill | null = null
  private readonly reconnectTime = 5000 // Reconnect after 5 seconds

  connect() {
    const userStore = useUserStore()
    const token = userStore.token

    // Close the old connection
    if (this.eventSource) {
      this.eventSource.close()
    }

    // Create a new connection (the token is passed as a URL parameter)
    const url = `${BASE_URL}/api/push/connect?t=${token}`
    this.eventSource = new EventSourcePolyfill(url, {
      heartbeatTimeout: 60000, // 60-second timeout
    })

    // Listen for connection open
    this.eventSource.onopen = () => {
      console.log('[SSE] Connection established')
    }

    // Listen for errors
    this.eventSource.onerror = (error) => {
      console.error('[SSE] Connection error:', error)
      this.eventSource?.close()
      // Retry after 3 seconds
      setTimeout(() => this.connect(), this.reconnectTime)
    }

    // Listen for heartbeats
    this.addEventListener('heartbeat', (data) => {
      console.log('[SSE] Heartbeat:', data)
    })

    // Listen for new messages
    this.addEventListener('com.iboot.push.new.message', (data) => {
      console.log('[SSE] New message received:', data)
      // Trigger a message notification
    })

    // Listen for read events
    this.addEventListener('com.iboot.push.message.read', (data) => {
      console.log('[SSE] Message read:', data)
      // Update message state
    })
  }

  addEventListener<T extends keyof PushEventMap>(
    type: string,
    handler: (data: PushEventMap[T]) => void
  ) {
    this.eventSource?.addEventListener(type, (event) => {
      try {
        const data = JSON.parse(event.data)
        handler(data)
      } catch (error) {
        console.error('[SSE] Failed to parse the message:', error)
      }
    })
  }

  disconnect() {
    this.eventSource?.close()
    this.eventSource = null
  }
}

// Export the singleton
export const PushClient = new PushClientClass()
```

### 4.2 Vue Composable

#### 4.2.1 usePush.ts - Push Composable

```typescript
import { onMounted, onUnmounted } from 'vue'
import { PushClient } from '@/utils/eventsource'
import { usePushStore } from '@/stores/push'

export function usePush() {
  const pushStore = usePushStore()

  onMounted(() => {
    // Establish the SSE connection
    PushClient.connect()
  })

  onUnmounted(() => {
    // Disconnect
    PushClient.disconnect()
  })

  return {
    isConnected: () => pushStore.isConnected,
    onlineUsers: () => pushStore.onlineUsers,
    unreadCount: () => pushStore.unreadCount,
  }
}
```

### 4.3 UI Components

#### 4.3.1 NotificationBell.vue - Notification Bell Component

```vue
<template>
  <el-badge :value="unreadCount" :max="99" class="notification-badge">
    <el-button text @click="toggleDropdown">
      <el-icon><Bell /></el-icon>
    </el-button>
  </el-badge>

  <el-dropdown trigger="click" @command="handleCommand">
    <div class="notification-panel">
      <NotificationList :messages="messages" />
    </div>
  </el-dropdown>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted } from 'vue'
import { PushClient } from '@/utils/eventsource'
import { usePushStore } from '@/stores/push'

const pushStore = usePushStore()
const unreadCount = computed(() => pushStore.unreadCount)
const messages = computed(() => pushStore.messages)

// Listen for new message pushes
PushClient.addEventListener('com.iboot.push.new.message', (data) => {
  pushStore.addMessage(data)
})

// Listen for read notifications
PushClient.addEventListener('com.iboot.push.message.read', (data) => {
  pushStore.markAsRead(data.messageIds)
})
</script>
```

---

## 5. Message Push Triggers

### 5.1 In-App Message Push

When user A sends a message to user B:

```java
// MessageApplicationService.java
@Transactional
public Message createMessage(Message message) {
    // 1. Save the message to the database
    messageMapper.insert(message);

    // 2. Publish the message-sent event
    MessageSentEvent event = new MessageSentEvent(this,
        message.getSenderId(),
        message.getRecipientId(),
        convertToPushVO(message)
    );
    applicationEventPublisher.publishEvent(event);

    return message;
}
```

### 5.2 Message Read Notifications

When a user reads messages:

```java
// MessageApplicationService.java
@Transactional
public void markMessagesAsRead(List<Long> messageIds, Long readerId) {
    // 1. Update the message state
    messageMapper.markAsRead(messageIds, readerId);

    // 2. Query the message senders
    List<Long> senderIds = messageMapper.findSenderIdsByMessageIds(messageIds);

    // 3. Publish the message-read event
    MessageReadEvent event = new MessageReadEvent(this,
        readerId,
        messageIds,
        senderIds,
        LocalDateTime.now()
    );
    applicationEventPublisher.publishEvent(event);
}
```

### 5.3 Extending Business Events

Custom events can trigger pushes:

```java
// Publish a system notification event
SystemNotifyEvent notifyEvent = new SystemNotifyEvent(
    userId,
    "System notification",
    "Your account information has been updated"
);
applicationEventPublisher.publishEvent(notifyEvent);
```

---

## 6. Monitoring Metrics

### 6.1 Connection Count Metric

```java
// SseEmitterManager.connect()
pushMetrics.updatePushConnectionCount(emitters.size());
```

| Metric name | Type | Description |
|---------|------|------|
| `push_connection_active` | Gauge | Current online connections |

### 6.2 Push Success/Failure Metrics

```java
// PushEventService.sendToUser()
if (success) {
    pushMetrics.recordPushEventSent();
} else {
    pushMetrics.recordPushEventFailed();
}
```

| Metric name | Type | Description |
|---------|------|------|
| `push_event_sent` | Counter | Cumulative successful pushes |
| `push_event_failed` | Counter | Cumulative failed pushes |

### 6.3 Prometheus Configuration

Application metrics are scraped centrally by `docker/scripts/prometheus/prometheus.yml`, with one job
per backend module and targets at `host.docker.internal:<port>` for both host development and
container deployment:

```yaml
# prometheus.yml (excerpt)
scrape_configs:
  - job_name: 'iboot-notify'
    static_configs:
      - targets: ['host.docker.internal:8084']
    metrics_path: '/actuator/prometheus'
```

### 6.4 Grafana Panels

There is no preset panel for SSE push metrics yet. Add one in a custom dashboard JSON under
`docker/scripts/grafana/provisioning/dashboards/custom/` (for example "iBoot Backend Overview" or
"iBoot Business Dashboard"). Changes must be made in the JSON file; UI edits are overwritten by
provisioning:

```json
{
  "panels": [
    {
      "title": "SSE connections",
      "targets": [
        {
          "expr": "push_connection_active"
        }
      ]
    },
    {
      "title": "Push success rate",
      "targets": [
        {
          "expr": "rate(push_event_sent[5m]) / (rate(push_event_sent[5m]) + rate(push_event_failed[5m]))"
        }
      ]
    }
  ]
}
```

---

## 7. API Endpoints

### 7.1 Connection Endpoint

**Request**

```
GET /api/push/connect?t=<JWT_TOKEN>
```

**Response**

`Content-Type: text/event-stream`

```
id: connected
event: connected
data: connected

id: 123456
event: com.iboot.push.new.message
data: {"id":"msg123","senderId":1,"content":"Hello","createTime":"2026-03-12T10:00:00"}

id: heartbeat-1
event: heartbeat
data: {"timestamp":1710237600}
```

### 7.2 Online Status Endpoint

**Request**

```
GET /api/push/status
Authorization: Bearer <JWT_TOKEN>
```

**Response**

```json
{
  "code": 200,
  "data": {
    "online": true,
    "totalOnline": 15
  }
}
```

---

## 8. Usage Examples

### 8.1 Backend Push Example

```java
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final PushEventService pushEventService;

    /**
     * Send an approval notification
     */
    public void sendApprovalNotice(Long userId, String title, String content) {
        Map<String, String> noticeData = new HashMap<>();
        noticeData.put("title", title);
        noticeData.put("content", content);
        noticeData.put("type", "approval");

        PushEvent event = PushEvent.builder()
            .id(UUID.randomUUID().toString())
            .type("com.iboot.push.system.notification")
            .source("/notification")
            .time(Instant.now().toString())
            .data(noticeData)
            .targetUserId(userId)
            .build();

        pushEventService.sendToUser(userId, event);
    }
}
```

### 8.2 Frontend Integration Example

```vue
<template>
  <div class="app">
    <NotificationBell />
    <router-view />
  </div>
</template>

<script setup lang="ts">
import { onMounted } from 'vue'
import { PushClient } from '@/utils/eventsource'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()

onMounted(() => {
  // Establish the SSE connection after login
  if (userStore.token) {
    PushClient.connect()
  }
})
</script>
```

---

## 9. Best Practices

### 9.1 Performance Optimization

1. **Connection timeout**: it is recommended to set it to 1 hour to avoid long-lived connections holding resources
2. **Heartbeat interval**: 30 seconds is a good balance between keeping the connection alive and avoiding extra traffic
3. **Reconnection**: use exponential backoff on the client (3s → 6s → 12s → 30s)

### 9.2 Error Handling

1. **Server**: catch `IOException` and clean up disconnected connections
2. **Client**: listen for `onerror` and reconnect
3. **Fallback**: use polling when SSE is unavailable

### 9.3 Security Notes

1. **Token transmission**: always use HTTPS when passing the token as a URL parameter
2. **Connection authentication**: `/api/push/**` is not on the allow-list and must pass JWT authentication
3. **Rate limiting**: it is recommended to rate-limit push frequency to prevent abuse

### 9.4 Cluster Deployment

1. **Redis configuration**: set `broadcaster: redis` for multi-instance deployments
2. **Channel naming**: use different Redis channels per environment (for example `iboot:push:events:dev`, `iboot:push:events:prod`)
3. **Sticky sessions**: use load-balancer sticky sessions where possible

---

## 10. Troubleshooting

### Q1: The SSE connection closes immediately after it is established?

**Checkpoints**:
1. Confirm that the JWT token is valid and not expired
2. Check the server's `iboot.push.sse.timeout` configuration
3. Check the browser console for CORS errors

### Q2: Messages do not arrive in a multi-instance deployment?

**Solution**:
1. Confirm that `broadcaster` is set to `redis`
2. Check the Redis connection
3. Confirm that the Redis channel configuration matches

### Q3: The frontend does not receive a specific event type?

**Checkpoints**:
1. Confirm that the event type names match (for example `com.iboot.push.new.message` vs `message_new`)
2. Check that `PushEvent.type` is set correctly
3. Inspect the SSE stream in the browser developer tools Network panel

### Q4: The heartbeat event format differs from other events?

**Explanation**: the heartbeat is sent directly by `SseEmitterManager` as plain text; business events use
the `PushEvent` object as JSON. The frontend must handle them separately by `event.type`.

### Q5: How do I test SSE push?

**Method 1**: use curl
```bash
curl https://localhost:8084/api/push/connect?t=<YOUR_TOKEN>
```

**Method 2**: use the browser console
```javascript
const token = localStorage.getItem('token')
const es = new EventSource(`https://localhost:8084/api/push/connect?t=${token}`)
es.onmessage = (e) => console.log('Message received:', e.data)
es.addEventListener('com.iboot.push.new.message', (e) => console.log('New message:', JSON.parse(e.data)))
```

---

## Appendix: Related Files

### Backend Core Files

| File path | Description |
|---------|------|
| `infrastructure/push/PushEvent.java` | Push event definition |
| `infrastructure/push/SseEmitterManager.java` | SSE connection manager |
| `infrastructure/push/PushEndpoint.java` | SSE endpoint controller |
| `infrastructure/push/PushEventService.java` | Push event service |
| `infrastructure/push/RedisPushEventBroadcaster.java` | Redis cluster event broadcast |
| `infrastructure/push/MessagePushListener.java` | Message push listener |
| `infrastructure/push/PushProperties.java` | Push configuration properties |

### Modified Backend Files

| File path | Change |
|---------|----------|
| `infrastructure/security/JwtAuthenticationFilter.java` | Support passing the token as a URL parameter |
| `infrastructure/security/SecurityUtils.java` | Support reading user information from the principal |
| `interfaces/controller/MenuController.java` | Change how user information is read |
| `infrastructure/aspect/LogAspect.java` | Change how user information is read |
| `infrastructure/config/SecurityWhitelistConfig.java` | Remove the /api/push/** allow-list entry |

### Frontend Files

| File path | Description |
|---------|------|
| `iboot-portal/src/utils/eventsource.ts` | SSE client wrapper |
| `iboot-portal/src/stores/push.ts` | Push Store |
| `iboot-portal/src/composables/usePush.ts` | Push Composable |
| `iboot-portal/src/components/Notification/NotificationBell.vue` | Notification bell component |
| `iboot-portal/src/components/Notification/NotificationList.vue` | Notification list component |

### Configuration Files

| File path | Configuration |
|---------|--------|
| `iboot-notify/src/main/resources/application.yml` | `iboot.push.*` configuration |
