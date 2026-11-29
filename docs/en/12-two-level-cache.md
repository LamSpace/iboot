# 12 Two-Level Cache Design

> Language: [English](./12-two-level-cache.md) · [中文](../zh/12-二级缓存设计.md)

## Table of Contents

1. [Overview](#overview)
2. [Cache Architecture](#cache-architecture)
3. [Core Components](#core-components)
4. [Cache Strategies](#cache-strategies)
5. [Distributed Cache Consistency](#distributed-cache-consistency)
6. [Cache Usage Guide](#cache-usage-guide)
7. [Cache Monitoring](#cache-monitoring)
8. [Performance Optimization](#performance-optimization)
9. [Troubleshooting](#troubleshooting)

---

## Overview

### 12.1 Design Background

iBoot uses a frontend/backend separation architecture, and the database becomes a performance
bottleneck under high concurrency. To improve response time and throughput, it uses a two-level cache
architecture: L1 (Caffeine local cache) + L2 (Redis distributed cache).

### 12.2 Cache Architecture Advantages

| Feature | L1 (Caffeine) | L2 (Redis) | Two-level combination |
|------|---------------|-------------|--------------|
| Access latency | Nanoseconds (memory) | Milliseconds (network) | Nanoseconds on L1 hit |
| Storage capacity | Limited (JVM heap) | Large (independent storage) | Balances capacity and speed |
| Data sharing | Single node | Shared across nodes | Balances performance and sharing |
| Best for | Hot data | Full cached data | Tiered caching strategy |

### 12.3 Technology Choices

| Component | Technology | Version | Rationale |
|------|------|------|----------|
| L1 local cache | Caffeine | 3.1.8 | High-performance GitHub cache library, faster than Guava and Ehcache |
| L2 distributed cache | Redis | 8.8.x | Mature distributed cache with persistence and clustering |
| Cache management | Spring Cache | 7.0.x | Unified cache abstraction aligned with Spring Framework 7 |
| Serialization | Jackson | 3.0.x | Boot 4 default serialization; the legacy 2.x line is 2.20.2 |

### 12.4 Performance Comparison

```
┌────────────────────────────────────────────────────────────┐
│               Access latency comparison (lower is better)  │
├────────────────────────────────────────────────────────────┤
│  L1 Caffeine:    ████████░░░░░░░░░░░░░░░░  ~100ns          │
│  L2 Redis:       ████████████████████████░░  ~1ms           │
│  Database:       ██████████████████████████████  ~10ms      │
└────────────────────────────────────────────────────────────┘
```

**Performance gains:**
- L1 hit: **100×** faster than the database
- L2 hit: **10×** faster than the database
- Typical scenario: 80%+ cache hit rate and **80%** lower average response time

---

## Cache Architecture

### 12.5 Overall Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                    Application layer                            │
│  ┌──────────────────────────────────────────────────────────┐   │
│  │  @Cacheable(value = "sys_config", key = "#configKey")   │   │
│  │  public String getConfigValue(String configKey) { ... } │   │
│  └──────────────────────────────────────────────────────────┘   │
└─────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────────┐
│                TwoLevelCacheManager                             │
│  ┌──────────────────────────────────────────────────────────┐   │
│  │  computeIfAbsent(name → TwoLevelCache)                   │   │
│  │  - cacheMap: ConcurrentHashMap<String, TwoLevelCache>    │   │
│  └──────────────────────────────────────────────────────────┘   │
└─────────────────────────────────────────────────────────────────┘
                              │
              ┌───────────────┴───────────────┐
              │                               │
              ▼                               ▼
┌─────────────────────────┐     ┌─────────────────────────┐
│    L1: CaffeineCache    │     │     L2: RedisCache      │
│  ┌───────────────────┐  │     │  ┌───────────────────┐  │
│  │  ConcurrentHashMap│  │     │  │   Redis Hash      │  │
│  │  maxSize: 10000   │  │     │  │   TTL: 30min      │  │
│  │  expire: 5min     │  │     │  │   JSON Serialize  │  │
│  └───────────────────┘  │     │  └───────────────────┘  │
└─────────────────────────┘     └─────────────────────────┘
              │                               │
              │                               │
              └───────────────┬───────────────┘
                              │
              ┌───────────────┴───────────────┐
              │                               │
              ▼                               ▼
      ┌───────────────┐              ┌───────────────┐
      │  Return result│              │  Database query│
      │  (L1/L2 hit)  │              │  (cache miss) │
      └───────────────┘              └───────────────┘
```

### 12.6 Read Flow (Cache-Aside)

```
                    Read request
                       │
                       ▼
            ┌─────────────────────┐
            │   1. Query L1 cache │
            │   (Caffeine local)  │
            └──────────┬──────────┘
                       │
           ┌───────────┴───────────┐
           │                       │
       ┌───▼───┐              ┌───▼───┐
       │ Hit   │              │ Miss  │
       │       │              │       │
       │Return │              ▼       │
       │       │    ┌─────────────────────┐
       │       │    │   2. Query L2 cache │
       │       │    │   (Redis distributed)│
       │       │    └──────────┬──────────┘
       │       │               │
       │       │   ┌───────────┴───────────┐
       │       │   │                       │
       │       │┌──▼───┐              ┌───▼───┐
       │       ││ Hit  │              │ Miss  │
       │       ││      │              │       │
       │       ││ 1. Return result    │       │
       │       ││ 2. Write back to L1 │       │
       │       ││    (Backfill)       │       │
       │       ││      │              │       │
       │       ││      ▼              │       │
       │       ││  Return result      │       │
       │       ││                     │       │
       │       ││                     ▼       │
       │       ││         ┌───────────────────┐
       │       ││         │ 3. Query database │
       │       ││         │    SELECT ...     │
       │       ││         └─────────┬─────────┘
       │       ││                   │
       │       ││         ┌─────────▼─────────┐
       │       ││         │   Write L1 + L2   │
       │       ││         │   (Write-Back)    │
       │       ││         └─────────┬─────────┘
       │       ││                   │
       │       ││                   ▼         │
       │       ││     Return result + write cache │
       │       ││                             │
       └───────┴┴─────────────────────────────┘
```

### 12.7 Write Flow (Write-Through)

```
                    Write request
                       │
                       ▼
            ┌─────────────────────┐
            │   1. Update database│
            │   INSERT/UPDATE     │
            └──────────┬──────────┘
                       │
                       ▼
            ┌─────────────────────┐
            │   2. Update L1 cache│
            │   l1Cache.put()     │
            └──────────┬──────────┘
                       │
                       ▼
            ┌─────────────────────┐
            │   3. Update L2 cache│
            │   l2Cache.put()     │
            └──────────┬──────────┘
                       │
                       ▼
            ┌─────────────────────┐
            │ 4. Publish eviction │
            │ Redis Pub/Sub       │
            │ cache:evict channel │
            └──────────┬──────────┘
                       │
                       ▼
            ┌─────────────────────┐
            │   Notify other nodes│
            │   Clear L1 cache    │
            └─────────────────────┘
```

### 12.8 Eviction Flow (Distributed Consistency)

```
┌──────────────────────────────────────────────────────────────────────┐
│                   Node A cache eviction flow                          │
├──────────────────────────────────────────────────────────────────────┤
│                                                                       │
│  ┌─────────┐    1. evict(key)    ┌─────────────────────────────┐    │
│  │ Business│────────────────────►│  TwoLevelCache.evict()      │    │
│  │ code    │                     │  1. l1Cache.evict(key)      │    │
│  └─────────┘                     │  2. l2Cache.evict(key)      │    │
│                                  │  3. publishEvictMessage()   │    │
│                                  └─────────────┬───────────────┘    │
│                                                │                     │
│                                                │ 2. Redis Pub/Sub   │
│                                                │ channel: cache:evict│
│                                                ▼                     │
│                                  ┌─────────────────────────────┐    │
│                                  │      Redis Message Broker   │    │
│                                  └─────────────┬───────────────┘    │
│                                                │                     │
│                              ┌─────────────────┼─────────────────┐  │
│                              │                 │                 │  │
│                              ▼                 ▼                 ▼  │
│                  ┌───────────────┐ ┌───────────────┐ ┌───────────────┐
│                  │    Node B     │ │    Node C     │ │    Node D     │
│                  │               │ │               │ │               │
│                  │ Listener recv │ │ Listener recv │ │ Listener recv │
│                  │ onMessage()   │ │ onMessage()   │ │ onMessage()   │
│                  │ evictLocal()  │ │ evictLocal()  │ │ evictLocal()  │
│                  └───────────────┘ └───────────────┘ └───────────────┘
│                                                                       │
└──────────────────────────────────────────────────────────────────────┘
```

---

## Core Components

### 12.9 TwoLevelCacheManager

**Responsibility:** implements Spring Cache's CacheManager and manages all two-level cache instances

**Core fields:**

| Field | Type | Description |
|------|------|------|
| l1CacheManager | CaffeineCacheManager | L1 cache manager |
| l2CacheManager | RedisCacheManager | L2 cache manager |
| redisTemplate | RedisTemplate<String, Object> | Redis operations template |
| metricsService | BusinessMetricsService | Business metrics service |
| cacheMap | Map<String, TwoLevelCache> | Cache instance map (ConcurrentHashMap) |

**Core methods:**

```java
public class TwoLevelCacheManager implements CacheManager {

    public static final String CACHE_EVICT_CHANNEL = "cache:evict";

    @Override
    public Cache getCache(String name) {
        return cacheMap.computeIfAbsent(name, cacheName -> {
            Cache l1Cache = l1CacheManager.getCache(cacheName);
            Cache l2Cache = l2CacheManager.getCache(cacheName);

            if (l1Cache == null || l2Cache == null) {
                log.warn("Failed to create TwoLevelCache for '{}'", cacheName);
                return null;
            }

            log.info("Created TwoLevelCache: {}", cacheName);
            TwoLevelCache cache = new TwoLevelCache(
                cacheName, l1Cache, l2Cache, redisTemplate, CACHE_EVICT_CHANNEL
            );
            cache.setMetricsService(metricsService);
            return cache;
        });
    }

    @Override
    public Collection<String> getCacheNames() {
        Set<String> names = new HashSet<>();
        names.addAll(l1CacheManager.getCacheNames());
        names.addAll(l2CacheManager.getCacheNames());
        return names;
    }

    public TwoLevelCache getTwoLevelCache(String name) {
        return cacheMap.get(name);
    }
}
```

### 12.10 TwoLevelCache

**Responsibility:** implements Spring Cache's Cache interface and wraps L1+L2 cache operations

**Core fields:**

| Field | Type | Description |
|------|------|------|
| name | String | Cache name |
| l1Cache | Cache | L1 Caffeine cache instance |
| l2Cache | Cache | L2 Redis cache instance |
| redisTemplate | RedisTemplate | Redis template (for Pub/Sub) |
| evictChannel | String | Eviction message channel |
| metricsService | BusinessMetricsService | Metrics service |

**Read method (get):**

```java
@Override
public ValueWrapper get(Object key) {
    // 1. Query the L1 local cache first
    ValueWrapper wrapper = l1Cache.get(key);
    if (wrapper != null) {
        log.debug("L1 cache hit: {}:{}", name, key);
        if (metricsService != null) {
            metricsService.recordCacheHit();
        }
        return wrapper;
    }

    // 2. L1 miss: query the L2 Redis cache
    wrapper = l2Cache.get(key);
    if (wrapper != null) {
        log.debug("L2 cache hit, backfill L1: {}:{}", name, key);
        if (metricsService != null) {
            metricsService.recordCacheHit();
        }
        // Backfill L1 (reverse synchronization)
        l1Cache.put(key, wrapper.get());
        return wrapper;
    }

    log.debug("Cache miss: {}:{}", name, key);
    if (metricsService != null) {
        metricsService.recordCacheMiss();
    }
    return null;
}
```

**Write method (put):**

```java
@Override
public void put(Object key, Object value) {
    if (value == null) {
        return;
    }
    log.debug("Put cache: {}:{}", name, key);
    // Write to L1 and L2 together
    l1Cache.put(key, value);
    l2Cache.put(key, value);
}
```

**Eviction method (evict):**

```java
@Override
public void evict(Object key) {
    log.debug("Evict cache: {}:{}", name, key);
    // Clear L1 and L2
    l1Cache.evict(key);
    l2Cache.evict(key);
    // Publish an eviction message so other nodes clear their L1
    publishEvictMessage(key.toString());
}

@Override
public void clear() {
    log.debug("Clear cache: {}", name);
    l1Cache.clear();
    l2Cache.clear();
    // Publish a full-clear message
    publishEvictMessage("*");
}
```

**Local eviction method (called by listeners):**

```java
/**
 * Clear only the local L1 cache (called by the Pub/Sub listener)
 */
public void evictLocal(Object key) {
    if ("*".equals(key)) {
        l1Cache.clear();
    } else {
        l1Cache.evict(key);
    }
}
```

**Publish eviction message:**

```java
private void publishEvictMessage(String key) {
    if (redisTemplate != null && evictChannel != null) {
        String message = name + ":" + key;
        redisTemplate.convertAndSend(evictChannel, message);
        log.debug("Published evict message: {}", message);
    }
}
```

### 12.11 CacheEvictMessageListener

**Responsibility:** listens to Redis Pub/Sub messages and clears the local L1 cache

**Core methods:**

```java
public class CacheEvictMessageListener implements MessageListener {

    private final TwoLevelCacheManager cacheManager;

    public CacheEvictMessageListener(TwoLevelCacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String messageBody = new String(message.getBody(), StandardCharsets.UTF_8);
        log.debug("Received cache evict message: {}", messageBody);

        try {
            // Message format: cacheName:key
            int separatorIndex = messageBody.indexOf(':');
            if (separatorIndex > 0) {
                String cacheName = messageBody.substring(0, separatorIndex);
                String key = messageBody.substring(separatorIndex + 1);

                TwoLevelCache cache = cacheManager.getTwoLevelCache(cacheName);
                if (cache != null) {
                    cache.evictLocal(key);
                    log.debug("Evicted local cache: {}:{}", cacheName, key);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to process cache evict message: {}", messageBody, e);
        }
    }

    /**
     * Register the listener with the Redis message listener container
     */
    public static void register(RedisMessageListenerContainer container,
                                TwoLevelCacheManager cacheManager) {
        CacheEvictMessageListener listener = new CacheEvictMessageListener(cacheManager);
        MessageListenerAdapter adapter = new MessageListenerAdapter(listener, "onMessage");
        adapter.afterPropertiesSet();
        container.addMessageListener(adapter, new ChannelTopic(TwoLevelCacheManager.CACHE_EVICT_CHANNEL));
        log.info("Registered cache evict message listener on channel: {}",
                TwoLevelCacheManager.CACHE_EVICT_CHANNEL);
    }
}
```

### 12.12 RedisConfig

**Configuration constants:**

```java
@Configuration
@EnableCaching
public class RedisConfig {

    /**
     * Default L1 cache TTL (minutes)
     */
    private static final long L1_CACHE_TTL_MINUTES = 5;

    /**
     * Maximum number of L1 cache entries
     */
    private static final long L1_CACHE_MAX_SIZE = 10000;

    /**
     * Default L2 cache TTL (minutes)
     */
    private static final long L2_CACHE_TTL_MINUTES = 30;
}
```

**L1 Caffeine cache manager:**

```java
@Bean
public CaffeineCacheManager caffeineCacheManager() {
    CaffeineCacheManager cacheManager = new CaffeineCacheManager();
    cacheManager.setCaffeine(Caffeine.newBuilder()
            .initialCapacity(100)
            .maximumSize(L1_CACHE_MAX_SIZE)
            .expireAfterWrite(Duration.ofMinutes(L1_CACHE_TTL_MINUTES))
            .recordStats());  // Enable statistics
    return cacheManager;
}
```

**L2 Redis cache manager:**

```java
@Bean
public RedisCacheManager redisCacheManager(RedisConnectionFactory connectionFactory) {
    // Configure a JSON serializer that carries type information
    ObjectMapper objectMapper = new ObjectMapper();
    objectMapper.setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.ANY);
    objectMapper.activateDefaultTyping(
            LaissezFaireSubTypeValidator.instance,
            ObjectMapper.DefaultTyping.NON_FINAL,
            JsonTypeInfo.As.PROPERTY);
    objectMapper.registerModule(new JavaTimeModule());

    GenericJackson2JsonRedisSerializer jsonSerializer =
        new GenericJackson2JsonRedisSerializer(objectMapper);

    RedisCacheConfiguration cacheConfig = RedisCacheConfiguration.defaultCacheConfig()
            .entryTtl(Duration.ofMinutes(L2_CACHE_TTL_MINUTES))
            .serializeKeysWith(RedisSerializationContext.SerializationPair
                    .fromSerializer(new StringRedisSerializer()))
            .serializeValuesWith(RedisSerializationContext.SerializationPair
                    .fromSerializer(jsonSerializer))
            .disableCachingNullValues();  // Do not cache nulls

    return RedisCacheManager.builder(connectionFactory)
            .cacheDefaults(cacheConfig)
            .build();
}
```

**Two-level cache manager (primary manager):**

```java
@Bean
@Primary
public CacheManager cacheManager(CaffeineCacheManager caffeineCacheManager,
                                 RedisCacheManager redisCacheManager,
                                 RedisTemplate<String, Object> redisTemplate,
                                 BusinessMetricsService metricsService) {
    return new TwoLevelCacheManager(
        caffeineCacheManager,
        redisCacheManager,
        redisTemplate,
        metricsService
    );
}
```

**Redis message listener container:**

```java
@Bean
public RedisMessageListenerContainer redisMessageListenerContainer(
        RedisConnectionFactory connectionFactory,
        CacheManager cacheManager) {
    RedisMessageListenerContainer container = new RedisMessageListenerContainer();
    container.setConnectionFactory(connectionFactory);

    // Register the cache eviction message listener
    if (cacheManager instanceof TwoLevelCacheManager twoLevelCacheManager) {
        CacheEvictMessageListener.register(container, twoLevelCacheManager);
    }

    return container;
}
```

**RedisTemplate configuration (JSON serialization):**

```java
@Bean
public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory connectionFactory) {
    RedisTemplate<String, Object> template = new RedisTemplate<>();
    template.setConnectionFactory(connectionFactory);

    Jackson2JsonRedisSerializer<Object> jackson2JsonRedisSerializer =
        new Jackson2JsonRedisSerializer<>(Object.class);

    ObjectMapper objectMapper = new ObjectMapper();
    objectMapper.setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.ANY);
    objectMapper.activateDefaultTyping(
        LaissezFaireSubTypeValidator.instance,
        ObjectMapper.DefaultTyping.NON_FINAL
    );
    objectMapper.registerModule(new JavaTimeModule());

    jackson2JsonRedisSerializer.setObjectMapper(objectMapper);

    StringRedisSerializer stringRedisSerializer = new StringRedisSerializer();

    // Keys use String serialization
    template.setKeySerializer(stringRedisSerializer);
    template.setHashKeySerializer(stringRedisSerializer);
    // Values use Jackson JSON serialization
    template.setValueSerializer(jackson2JsonRedisSerializer);
    template.setHashValueSerializer(jackson2JsonRedisSerializer);

    template.afterPropertiesSet();
    return template;
}
```

---

## Cache Strategies

### 12.13 Cache Configuration Parameters

| Parameter | Default | Description | Tuning advice |
|------|--------|------|----------|
| L1_CACHE_TTL_MINUTES | 5 | L1 cache TTL | Hot data can be shortened to 1-2 minutes |
| L1_CACHE_MAX_SIZE | 10000 | Maximum L1 entries | Adjust by JVM heap |
| L2_CACHE_TTL_MINUTES | 30 | L2 cache TTL | Static data can be extended to 60 minutes |
| initialCapacity | 100 | Initial L1 capacity | Adjust by expected cache volume |

### 12.14 Cache Annotations

**@Cacheable (query caching):**

```java
@Service
public class ConfigApplicationService {

    public static final String CACHE_NAME = "sys_config";

    /**
     * Get a configuration value by key
     * Uses the two-level cache: local Caffeine, then Redis, then the database
     */
    @Cacheable(value = CACHE_NAME, key = "#configKey", unless = "#result == null")
    public String getConfigValue(String configKey) {
        return configRepository.findByConfigKey(configKey)
                .map(Config::getConfigValue)
                .orElse(null);
    }
}
```

**Parameter descriptions:**

| Parameter | Description | Example |
|------|------|------|
| value | Cache name (corresponds to cache configuration) | `"sys_config"` |
| key | Cache key (SpEL expression) | `"#configKey"`, `"#user.id"` |
| condition | Cache condition (SpEL expression) | `"#result != null"` |
| unless | Exclusion condition (SpEL expression) | `"#result == null"` |
| cacheManager | Specify the cache manager | `"cacheManager"` |

**@CacheEvict (cache eviction):**

```java
@Service
public class ConfigApplicationService {

    /**
     * Create a system configuration
     * Clear the cache for this configuration key after saving
     */
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(value = CACHE_NAME, key = "#config.configKey")
    public Config createConfig(Config config) {
        // ...
    }

    /**
     * Update a system configuration
     * Clear the cache for this configuration key after saving
     */
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(value = CACHE_NAME, key = "#config.configKey")
    public boolean updateConfig(Config config) {
        // ...
    }

    /**
     * Refresh the cache
     * Clear all system configuration caches
     */
    @CacheEvict(value = CACHE_NAME, allEntries = true)
    public void refreshCache() {
        log.info("Configuration cache cleared; it will reload on the next query");
    }

    /**
     * Clear the cache for a configuration key
     */
    @CacheEvict(value = CACHE_NAME, key = "#configKey")
    public void evictConfigCache(String configKey) {
        log.debug("Clear configuration cache: {}", configKey);
    }
}
```

**Parameter descriptions:**

| Parameter | Description | Example |
|------|------|------|
| value | Cache name | `"sys_config"` |
| key | Cache key | `"#configKey"` |
| allEntries | Whether to clear all entries | `true` / `false` |
| beforeInvocation | Whether to clear before the method runs | `false` (default, clears after execution) |

**@CachePut (cache update):**

```java
/**
 * Update the cache without executing the method
 * Useful when a forced cache refresh is needed
 */
@CachePut(value = CACHE_NAME, key = "#user.id")
public User updateUserCache(User user) {
    return user;
}
```

### 12.15 SpEL Expression Examples

| Expression | Description |
|--------|------|
| `#configKey` | References the method parameter configKey |
| `#user.id` | References the id property of the method parameter user |
| `#result` | References the method return value |
| `#root.args[0]` | References the first argument |
| `#root.methodName` | References the method name |

### 12.16 Cache Naming Conventions

| Cache name | Purpose | Data type |
|----------|------|----------|
| `sys_config` | System configuration | String |
| `sys_dict` | Data dictionary | List<DictData> |
| `sys_menu` | Menu permissions | List<Menu> |
| `sys_user` | User information | User |
| `sys_role` | Role information | Role |
| `user_token` | User token | String |

---

## Distributed Cache Consistency

### 12.17 Consistency Model

iBoot uses **eventual consistency**, with Redis Pub/Sub providing cross-node cache invalidation
notifications:

```
┌─────────────────────────────────────────────────────────────┐
│              Distributed cache consistency guarantees        │
├─────────────────────────────────────────────────────────────┤
│                                                             │
│  1. Same-node read/write consistency: strong (write then read takes effect immediately) │
│  2. Cross-node consistency: eventual (seconds-level latency)│
│  3. Cache/database consistency: eventual (cache cleared after transaction commit) │
│                                                             │
└─────────────────────────────────────────────────────────────┘
```

### 12.18 Eviction Message Format

```
Channel: cache:evict
Format: cacheName:key
Example: sys_config:user:1001
Full clear: sys_config:*
```

### 12.19 Multi-Node Deployment Scenario

```
┌─────────────────────────────────────────────────────────────────┐
│                         Nginx load balancing                     │
└─────────────────────────┬───────────────────────────────────────┘
                          │
        ┌─────────────────┼─────────────────┐
        │                 │                 │
        ▼                 ▼                 ▼
   ┌─────────┐       ┌─────────┐       ┌─────────┐
   │ Node A  │       │ Node B  │       │ Node C  │
   │ L1 Cache│       │ L1 Cache│       │ L1 Cache│
   └────┬────┘       └────┬────┘       └────┬────┘
        │                 │                 │
        └─────────────────┼─────────────────┘
                          │
                          ▼
                   ┌─────────────┐
                   │    Redis    │
                   │  Pub/Sub    │
                   │ cache:evict │
                   └─────────────┘
```

**Scenario:**

1. **Node A updates data**
   - Updates the database
   - Updates node A's L1+L2 cache
   - Publishes an eviction message to the `cache:evict` channel

2. **Nodes B and C receive the message**
   - The listener receives the message
   - Parses cacheName and key
   - Clears the local L1 cache

3. **Subsequent requests**
   - L1 misses on nodes B and C
   - Fetch from L2 Redis (already current)
   - Write back to L1

### 12.20 Notes

| Scenario | Handling |
|------|----------|
| Single-node update | Clear local L1+L2 and publish a Pub/Sub message |
| Batch update | Use `allEntries=true` to clear everything |
| Listener exception | Log it; do not affect the main business flow |
| Message loss | A Redis restart may lose messages; in extreme cases wait for L2 to expire |

---

## Cache Usage Guide

### 12.21 Suitable Scenarios

**Data suitable for caching:**

- ✅ Frequently read, rarely modified data (system configuration, dictionaries)
- ✅ Expensive-to-compute, stable data (statistics reports)
- ✅ Hot data (homepage recommendations, popular products)
- ✅ Permission-related data (user information, menu permissions)

**Data unsuitable for caching:**

- ❌ Frequently changing data (inventory counts, flash-sale state)
- ❌ Data requiring extreme real-time accuracy (stock prices, auction state)
- ❌ Large data sets with scattered access (historical logs)
- ❌ Sensitive data that must be revoked in real time

### 12.22 Best Practices

**1. Choose cache keys carefully**

```java
// ✅ Recommended: use the business unique identifier as the key
@Cacheable(value = "sys_user", key = "#userId")
public User getUserById(Long userId) { ... }

// ✅ Recommended: use SpEL for composite keys
@Cacheable(value = "sys_menu", key = "#userId + ':menus'")
public List<Menu> getUserMenus(Long userId) { ... }

// ❌ Avoid: using a whole object as the key
@Cacheable(value = "sys_user", key = "#user")  // The user object may be large
public User getUser(User user) { ... }
```

**2. Set reasonable TTLs**

```java
// Hot data: 1-5 minutes
// Warm data: 10-30 minutes
// Cold data: 1 hour or longer

// Data dictionary (rarely changes)
@Cacheable(value = "sys_dict", key = "#type")
public List<DictData> getDictData(String type) {
    // L2 defaults to 30 minutes, suitable for dictionary data
}
```

**3. Avoid cache penetration**

```java
// ✅ Recommended: use unless to exclude nulls
@Cacheable(value = "sys_config", key = "#configKey", unless = "#result == null")
public String getConfigValue(String configKey) { ... }

// ✅ Recommended: return Optional instead of null
public Optional<Config> getConfig(String key) {
    return Optional.ofNullable(configRepository.findByKey(key));
}
```

**4. Transaction and cache ordering**

```java
// ✅ Recommended: clear the cache after the transaction commits
@Transactional(rollbackFor = Exception.class)
@CacheEvict(value = CACHE_NAME, key = "#config.configKey")
public Config updateConfig(Config config) {
    // @CacheEvict runs after the transaction commits
    return configRepository.save(config);
}

// ❌ Avoid: clearing the cache before the transaction commits
@CacheEvict(...)
public Config updateConfig(Config config) {
    // If the transaction rolls back, the cache is cleared but the data is not updated
    return configRepository.save(config);
}
```

**5. Batch operation cache handling**

```java
// Scenario: batch update user status
@Transactional
@CacheEvict(value = "sys_user", allEntries = true)
public void batchUpdateStatus(List<Long> userIds, Integer status) {
    for (Long id : userIds) {
        userRepository.updateStatus(id, status);
    }
    // Clear all user caches directly; simple and reliable
}

// Or clear individual keys in a loop
@Transactional
public void batchUpdateStatus(List<Long> userIds, Integer status) {
    for (Long id : userIds) {
        userRepository.updateStatus(id, status);
        configApplicationService.evictConfigCache("user:" + id);
    }
}
```

### 12.23 Code Example

**Complete service class example:**

```java
@Slf4j
@Service
@RequiredArgsConstructor
public class DictApplicationService {

    public static final String CACHE_NAME = "sys_dict";
    private final DictRepository dictRepository;

    /**
     * Get dictionary data by type
     * Uses the two-level cache to optimize query performance
     */
    @Cacheable(value = CACHE_NAME, key = "#type", unless = "#result == null")
    public List<DictData> getDictDataByType(String type) {
        log.debug("Query dictionary data: type={}", type);
        return dictRepository.findDataByType(type);
    }

    /**
     * Add dictionary data
     * Clear the cache for the corresponding type
     */
    @Transactional
    @CacheEvict(value = CACHE_NAME, key = "#data.dictType")
    public DictData addDictData(DictData data) {
        dictRepository.insertData(data);
        return data;
    }

    /**
     * Update dictionary data
     * Clear the cache for the corresponding type
     */
    @Transactional
    @CacheEvict(value = CACHE_NAME, key = "#data.dictType")
    public boolean updateDictData(DictData data) {
        return dictRepository.updateData(data) > 0;
    }

    /**
     * Delete dictionary data
     * Clear the cache for the corresponding type
     */
    @Transactional
    public boolean deleteDictData(Long id) {
        DictData data = dictRepository.findById(id)
                .orElseThrow(() -> new BusinessException("Dictionary data not found"));

        boolean result = dictRepository.deleteById(id) > 0;

        if (result) {
            evictDictCache(data.getDictType());
        }
        return result;
    }

    /**
     * Clear the dictionary cache
     */
    @CacheEvict(value = CACHE_NAME, key = "#dictType")
    public void evictDictCache(String dictType) {
        log.debug("Clear dictionary cache: dictType={}", dictType);
    }

    /**
     * Refresh all dictionary caches
     */
    @CacheEvict(value = CACHE_NAME, allEntries = true)
    public void refreshCache() {
        log.info("Dictionary cache cleared");
    }
}
```

---

## Cache Monitoring

### 12.24 Business Metrics Collection

**BusinessMetricsService cache metrics:**

```java
@Service
@Slf4j
public class BusinessMetricsService {

    // Cache hit counters
    private AtomicInteger cacheHitCount;
    private AtomicInteger cacheTotalCount;

    // Cache hit-rate gauge
    private Gauge cacheHitRateGauge;

    @PostConstruct
    public void init() {
        cacheHitCount = new AtomicInteger(0);
        cacheTotalCount = new AtomicInteger(0);

        cacheHitRateGauge = Gauge.builder("cache_hit_rate_percent", this, this::calculateCacheHitRate)
                .description("Cache hit rate")
                .tag("application", "iboot-system")
                .baseUnit(BaseUnits.PERCENT)
                .register(meterRegistry);
    }

    /**
     * Record a cache hit
     */
    public void recordCacheHit() {
        cacheHitCount.incrementAndGet();
        cacheTotalCount.incrementAndGet();
    }

    /**
     * Record a cache miss
     */
    public void recordCacheMiss() {
        cacheTotalCount.incrementAndGet();
    }

    /**
     * Calculate the cache hit rate
     */
    private double calculateCacheHitRate() {
        int total = cacheTotalCount.get();
        if (total == 0) return 0.0;
        return (double) cacheHitCount.get() / total * 100;
    }
}
```

### 12.25 TwoLevelCache Metrics Integration

```java
@Override
public ValueWrapper get(Object key) {
    // L1 hit
    ValueWrapper wrapper = l1Cache.get(key);
    if (wrapper != null) {
        log.debug("L1 cache hit: {}:{}", name, key);
        if (metricsService != null) {
            metricsService.recordCacheHit();  // Record a hit
        }
        return wrapper;
    }

    // L2 hit
    wrapper = l2Cache.get(key);
    if (wrapper != null) {
        log.debug("L2 cache hit, backfill L1: {}:{}", name, key);
        if (metricsService != null) {
            metricsService.recordCacheHit();  // Record a hit
        }
        l1Cache.put(key, wrapper.get());  // Write back to L1
        return wrapper;
    }

    // Cache miss
    log.debug("Cache miss: {}:{}", name, key);
    if (metricsService != null) {
        metricsService.recordCacheMiss();  // Record a miss
    }
    return null;
}
```

### 12.26 Grafana Dashboard

**Cache hit-rate panel configuration:**

```json
{
  "title": "Cache hit rate",
  "type": "gauge",
  "targets": [
    {
      "expr": "cache_hit_rate_percent",
      "legendFormat": "Cache hit rate",
      "refId": "A"
    }
  ],
  "fieldConfig": {
    "defaults": {
      "unit": "percent",
      "min": 0,
      "max": 100,
      "thresholds": {
        "steps": [
          {"value": 0, "color": "red"},
          {"value": 60, "color": "yellow"},
          {"value": 80, "color": "green"}
        ]
      }
    }
  }
}
```

**Cache hit/miss trends:**

```promql
# Cache hit rate
rate(user_cache_hit_total[5m])

# Cache miss rate
rate(user_cache_miss_total[5m])

# Cache hit ratio
rate(user_cache_hit_total[5m]) / (rate(user_cache_hit_total[5m]) + rate(user_cache_miss_total[5m])) * 100
```

### 12.27 Caffeine Statistics

```java
@Bean
public CaffeineCacheManager caffeineCacheManager() {
    CaffeineCacheManager cacheManager = new CaffeineCacheManager();
    cacheManager.setCaffeine(Caffeine.newBuilder()
            .initialCapacity(100)
            .maximumSize(L1_CACHE_MAX_SIZE)
            .expireAfterWrite(Duration.ofMinutes(L1_CACHE_TTL_MINUTES))
            .recordStats());  // Enable statistics
    return cacheManager;
}
```

**Read the statistics:**

```java
// Through the Cache object
Cache nativeCache = caffeineCacheManager.getCache("sys_config").getNativeCache();
com.github.benmanes.caffeine.cache.Cache<?, ?> caffeineCache =
    (com.github.benmanes.caffeine.cache.Cache<?, ?>) nativeCache;

CacheStats stats = caffeineCache.stats();
long hitCount = stats.hitCount();
long missCount = stats.missCount();
double hitRate = stats.hitRate();
long averageLoadTime = stats.averageLoadTime();
```

---

## Performance Optimization

### 12.28 Cache Capacity Planning

**L1 Caffeine tuning:**

| Scenario | maximumSize | expireAfterWrite | Description |
|------|-------------|------------------|------|
| High-concurrency hot data | 5000 | 2 minutes | Limit capacity, refresh frequently |
| General business | 10000 | 5 minutes | Default configuration |
| Read-heavy, write-light | 20000 | 10 minutes | Larger capacity, longer TTL |

**Memory estimate:**

```
L1 memory ≈ entry count × average entry size

Assuming 1KB per entry:
- maximumSize=10000 → about 10MB heap
- maximumSize=20000 → about 20MB heap

Recommendation: keep total L1 memory below 5% of the JVM heap
```

**L2 Redis capacity planning:**

```
Redis memory = entry count × average entry size × replica count

Assumptions:
- 2KB per entry (after JSON serialization)
- 10 ten-thousand entries
- No replicas (single node)

Redis memory ≈ 100000 × 2KB = 200MB

Recommendation: reserve 30% headroom
```

### 12.29 Serialization Optimization

**Jackson serialization configuration:**

```java
ObjectMapper objectMapper = new ObjectMapper();

// Serialize only the necessary fields
objectMapper.setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.ANY);

// Enable type information (needed for deserialization)
objectMapper.activateDefaultTyping(
    LaissezFaireSubTypeValidator.instance,
    ObjectMapper.DefaultTyping.NON_FINAL,
    JsonTypeInfo.As.PROPERTY
);

// Register the Java 8 time module
objectMapper.registerModule(new JavaTimeModule());

// Optional: disable timestamp writes (smaller payloads)
objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
```

**Serialization performance comparison:**

| Serialization | Performance | Readability | Size | Recommended |
|------------|------|--------|------|----------|
| JDK default | Slow | Unreadable | Large | ❌ |
| Jackson JSON | Medium | Readable | Medium | ✅ |
| Protostuff | Fast | Unreadable | Small | High-performance scenarios |
| Kryo | Fast | Unreadable | Small | Internal systems |

### 12.30 Cache Warmup

**Warm hot data at application startup:**

```java
@Component
@Slf4j
public class CacheWarmup implements ApplicationRunner {

    @Autowired
    private ConfigApplicationService configService;

    @Autowired
    private DictApplicationService dictService;

    @Override
    public void run(ApplicationArguments args) {
        log.info("Starting cache warmup...");

        // Warm system configuration
        List<Config> configs = configService.getAllConfigs();
        for (Config config : configs) {
            configService.getConfigValue(config.getConfigKey());
        }

        // Warm data dictionaries
        List<String> dictTypes = Arrays.asList(
            "user_gender", "user_status", "role_status", "yes_no"
        );
        for (String type : dictTypes) {
            dictService.getDictDataByType(type);
        }

        log.info("Cache warmup complete: {} configurations and {} dictionary types",
                 configs.size(), dictTypes.size());
    }
}
```

### 12.31 Batch Query Optimization

**Avoid N+1 queries:**

```java
// ❌ Avoid: loop queries causing N database accesses
public List<User> getUsersByIds(List<Long> ids) {
    List<User> users = new ArrayList<>();
    for (Long id : ids) {
        users.add(getUserById(id));  // Each call triggers a cache check + database query
    }
    return users;
}

// ✅ Recommended: batch query
@Cacheable(value = "sys_user", key = "'batch:' + #ids.hashCode()")
public List<User> getUsersByIds(List<Long> ids) {
    return userRepository.findByIdIn(ids);  // One SQL query
}
```

---

## Troubleshooting

### 12.32 Cache Penetration

**Problem:** queries for non-existent data bypass the cache and hit the database directly

**Solutions:**

```java
// 1. Cache null values (with a short TTL)
public String getConfigValue(String configKey) {
    String value = configRepository.findByConfigKey(configKey)
            .map(Config::getConfigValue)
            .orElse("");  // Return an empty string instead of null

    if (value.isEmpty()) {
        // Manually cache the empty value for 5 minutes
        redisTemplate.opsForValue().set(
            "sys_config:" + configKey,
            "",
            5,
            TimeUnit.MINUTES
        );
    }
    return value;
}

// 2. Use unless to exclude nulls
@Cacheable(value = "sys_config", key = "#configKey", unless = "#result == null")
public String getConfigValue(String configKey) { ... }

// 3. Bloom filter (large-data scenarios)
@Component
public class BloomFilterUtil {
    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    public boolean mightExist(String key) {
        return redisTemplate.opsForValue().getBit("bloom:config", key.hashCode());
    }

    public void add(String key) {
        redisTemplate.opsForValue().setBit("bloom:config", key.hashCode(), true);
    }
}
```

### 12.33 Cache Breakdown

**Problem:** a hot key expires and a burst of requests penetrates the cache to the database

**Solutions:**

```java
// 1. Mutual exclusion (distributed lock)
public String getConfigValueWithLock(String configKey) {
    String value = redisTemplate.opsForValue().get("sys_config:" + configKey);
    if (value != null) {
        return value;
    }

    // Acquire the distributed lock
    RLock lock = redissonClient.getLock("lock:config:" + configKey);
    if (lock.tryLock()) {
        try {
            // Double check
            value = redisTemplate.opsForValue().get("sys_config:" + configKey);
            if (value != null) {
                return value;
            }

            // Query the database
            value = configRepository.findByConfigKey(configKey)
                    .map(Config::getConfigValue)
                    .orElse(null);

            if (value != null) {
                redisTemplate.opsForValue().set("sys_config:" + configKey, value);
            }
            return value;
        } finally {
            lock.unlock();
        }
    } else {
        // Failed to acquire the lock; wait and retry
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return getConfigValueWithLock(configKey);
    }
}

// 2. Logical expiration (never expires, refreshed asynchronously in the background)
public class CacheItem<T> {
    private T data;
    private long expireTime;  // Logical expiration time

    public boolean isExpired() {
        return System.currentTimeMillis() > expireTime;
    }
}
```

### 12.34 Cache Avalanche

**Problem:** many keys expire at once, or Redis goes down

**Solutions:**

```java
// 1. Randomized TTL
public void putWithRandomTtl(String key, Object value) {
    int baseTtl = 30;  // Base 30 minutes
    int randomTtl = baseTtl + new Random().nextInt(10);  // Random 0-10 minutes
    redisTemplate.opsForValue().set(key, value, randomTtl, TimeUnit.MINUTES);
}

// 2. Multi-level fallback
@Service
public class FallbackService {

    @Cacheable(value = "sys_config", key = "#configKey")
    public String getConfigValue(String configKey) {
        return configRepository.findByConfigKey(configKey)
                .map(Config::getConfigValue)
                .orElse(null);
    }

    // Fallback when Redis is unavailable
    @Cacheable(value = "local_config", key = "#configKey", cacheManager = "caffeineCacheManager")
    public String getConfigValueFallback(String configKey) {
        // Return from local configuration or a default
        return defaultConfigMap.get(configKey);
    }
}
```

### 12.35 Data Inconsistency

**Problem:** cache and database data disagree

**Investigation steps:**

1. Check the order of transactions and cache eviction
2. Check whether Pub/Sub messages propagate correctly
3. Check whether L2 TTLs are reasonable
4. Check for direct database operations that bypass the cache

**Recommended fixes:**

```java
// 1. Ensure the cache is cleared after the transaction commits
@Transactional(rollbackFor = Exception.class)
@CacheEvict(value = CACHE_NAME, key = "#config.configKey", beforeInvocation = false)
public Config updateConfig(Config config) {
    return configRepository.save(config);
}

// 2. Use beforeInvocation=true only where appropriate
// When a method may throw, beforeInvocation=false is safer
@CacheEvict(value = CACHE_NAME, allEntries = true, beforeInvocation = false)
public void batchUpdate() { ... }

// 3. Periodically check cache/database consistency
@Component
public class CacheConsistencyChecker {

    @Scheduled(cron = "0 0 2 * * ?")  // Every day at 2 AM
    public void checkAndFix() {
        // Compare cache and database
        // Repair inconsistent data
    }
}
```

### 12.36 Troubleshooting Commands

**Inspect Redis cache:**

```bash
# Redis provides TLS only and the default user is disabled; use a service account.
REDIS="redis-cli --tls --cacert docker/certs/ca/rootCA.pem --user iboot_system --pass $REDIS_SYSTEM_PASSWORD"

# List cache keys
$REDIS keys "sys_config:*"

# Get a cache value
$REDIS get "sys_config:user.id"

# Get the remaining TTL
$REDIS ttl "sys_config:user.id"

# Get the cache size
$REDIS memory usage "sys_config:user.id"
```

**Inspect Caffeine statistics:**

```java
// Through the Actuator endpoint
curl https://localhost:8080/actuator/metrics/cache.requests

# Or programmatically
CaffeineCacheManager manager = ...;
Cache<?, ?> cache = (Cache<?, ?>) manager.getCache("sys_config").getNativeCache();
CacheStats stats = cache.stats();
System.out.println("Hit rate: " + stats.hitRate());
```

---

## Appendix

### A. Configuration File List

| File | Section |
|------|------|
| `RedisConfig.java` | Cache bean configuration |
| `application.yml` | Redis connection configuration |

### B. Core Class List

| Class | Responsibility |
|------|------|
| `TwoLevelCacheManager` | Two-level cache manager |
| `TwoLevelCache` | Two-level cache implementation |
| `CacheEvictMessageListener` | Eviction message listener |
| `BusinessMetricsService` | Cache metrics collection |

### C. Cache Annotation Quick Reference

| Annotation | Purpose | Timing |
|------|------|------|
| `@Cacheable` | Query caching | Check the cache before the method runs |
| `@CachePut` | Update the cache | Update the cache after the method runs |
| `@CacheEvict` | Evict the cache | Evict after the method runs by default |

### D. Related Documentation

- [09 Backend Architecture](./09-backend-architecture.md) - DDD layered architecture
- [10 Backend Configuration](./10-backend-configuration.md) - Redis configuration
- [11 Observability](./11-observability.md) - Cache monitoring metrics
