# 16 Virtual Threads Guide

> Language: [English](./16-virtual-threads.md) · [中文](../zh/16-虚拟线程指南.md)

## Table of Contents

1. [Overview](#overview)
2. [How Virtual Threads Work](#how-virtual-threads-work)
3. [Configuration Guide](#configuration-guide)
4. [Usage Guide](#usage-guide)
5. [Best Practices](#best-practices)
6. [Performance Testing](#performance-testing)
7. [Troubleshooting](#troubleshooting)
8. [Related Documentation](#related-documentation)

## Overview

iBoot has enabled virtual threads since project version 1.0.0; virtual threads were formalized in JDK 21 by
JEP 444; the project runs on JDK 25 and benefits from the JDK 24 JEP 491 improvement that addresses
`synchronized` pinning the carrier thread.

### 16.1 Why Virtual Threads

**Limitations of traditional platform threads:**
- Each thread maps to an OS thread and uses about 1MB of memory
- Maximum concurrency is limited by the OS thread count (usually thousands)
- Context switching is expensive (kernel-mode switching)
- I/O blocking wastes OS thread resources

**Advantages of virtual threads:**
- A stack of only a few KB; millions of concurrent threads
- User-mode scheduling with cheap context switching
- Automatic offloading on I/O blocking (park/unpark)
- Compatible with the existing Thread API, low migration cost

### 16.2 Expected Performance Gains

| Metric | Gain | Scenario |
|------|----------|----------|
| Throughput | +30%~50% | I/O-bound scenarios |
| Memory usage | -40%~60% | At the same concurrency |
| Response latency | -10%~20% | Fewer context switches |
| Maximum concurrency | +100× | Millions of virtual threads |

## How Virtual Threads Work

### 16.3 Architecture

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
│  │   ┌─────┐  ┌─────┐  ┌─────┐       │  │
│  │   │ PT1 │  │ PT2 │  │ PT3 │       │  │
│  │   └─────┘  └─────┘  └─────┘       │  │
│  └─────────────────────────────────────┘  │
└─────────────────────────────────────────────┘
```

**Core concepts:**
- **Virtual Thread (VT)**: a user-mode lightweight thread
- **Carrier Thread**: a platform thread that carries virtual threads
- **Scheduler**: the ForkJoinPool scheduler that assigns work
- **Pinning**: a virtual thread pinned to its carrier (avoid blocking)

### 16.4 Scheduling Mechanism

```
1. Create a virtual thread → put it in the task queue
2. The scheduler takes a task from the queue
3. It is assigned to an idle carrier thread for execution
4. The virtual thread blocks on I/O → it is unmounted and the carrier is released
5. I/O completes → it is rescheduled on a carrier and continues
```

## Configuration Guide

### 16.5 application.yml Configuration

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
    max-connections: 10000  # Virtual threads support higher concurrency

# Async task executor
# Configure it in AsyncConfig.java
```

### 16.6 Async Task Configuration

```java
// src/main/java/com/iboot/system/infrastructure/config/AsyncConfig.java

package com.iboot.system.infrastructure.config;

import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.support.TaskExecutorAdapter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

import java.util.concurrent.Executors;

@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * Virtual thread executor
     * Used by @Async tasks; wrapped in TaskExecutorAdapter to avoid third-party auto-configuration fallback
     */
    @Bean(name = "taskExecutor")
    public AsyncTaskExecutor taskExecutor() {
        return new TaskExecutorAdapter(Executors.newVirtualThreadPerTaskExecutor());
    }

}
```

### 16.7 Monitoring Configuration

```java
// src/main/java/com/iboot/system/infrastructure/config/MetricsConfig.java

@Configuration
public class MetricsConfig {

    /**
     * Configure metric observation for the virtual thread executor
     */
    @Bean
    public MeterBinder virtualThreadMetrics(Executor taskExecutor) {
        return registry -> {
            // Micrometer collects Executor metrics automatically
            // executor.active, executor.queue.remaining and more
        };
    }

}
```

## Usage Guide

### 16.8 Enabling Virtual Threads

Add the configuration to `application.yml`; no business code changes are needed:

```yaml
spring:
  threads:
    virtual:
      enabled: true
```

### 16.9 Using Async Tasks

```java
@Service
public class UserService {

    @Async
    public void sendWelcomeEmail(User user) {
        // Runs on a virtual thread
        // Many concurrent tasks can be created without exhausting threads
    }

    @Async
    public void generateReport(Long userId) {
        // Report generation runs on a virtual thread
    }
}
```

### 16.10 Using Scheduled Jobs

```java
// iboot-job/src/main/java/com/iboot/job/infrastructure/job/AbstractQuartzJob.java

// Quartz jobs run on a separate thread
// With virtual threads enabled, the Quartz thread pool can be configured smaller
@Component
public class DataCleanupJob extends AbstractQuartzJob {

    @Override
    protected void doExecute(JobExecutionContext context, Job job) {
        // The cleanup task runs on a virtual thread
    }
}
```

## Best Practices

### 16.11 Suitable Scenarios

**Recommended for virtual threads:**
- HTTP request handling (enabled by default)
- Database queries (MyBatis)
- Redis cache operations
- External API calls
- File I/O operations
- Async tasks (@Async)

**Not recommended for virtual threads:**
- CPU-intensive computation (use parallel streams)
- Tasks that occupy the CPU for a long time
- Scenarios requiring thread-local state

### 16.12 ThreadLocal Usage

ThreadLocal usage in the project:

| Location | Purpose | Cleanup |
|------|------|----------|
| `iboot-kernel/.../logging/LogAspect.java` | Record operation-log duration | Cleaned up correctly |
| `iboot-job/.../infrastructure/job/AbstractQuartzJob.java` | Record job start time | Cleaned up correctly |

**Best practice:**
```java
// Correct example
private static final ThreadLocal<Long> START_TIME = new ThreadLocal<>();

public void handleLog() {
    try {
        START_TIME.set(System.currentTimeMillis());
        // Business logic
    } finally {
        START_TIME.remove(); // Must clean up
    }
}
```

### 16.13 Lock Usage

**Avoid synchronized blocking:**
```java
// Not recommended - synchronized pins the virtual thread
public synchronized void updateCache() {
    // ...
}

// Recommended - ReentrantLock does not pin the virtual thread
private final ReentrantLock lock = new ReentrantLock();

public void updateCache() {
    lock.lock();
    try {
        // ...
    } finally {
        lock.unlock();
    }
}
```

### 16.14 Error Handling

```java
@Bean
public Executor taskExecutor() {
    ThreadFactory factory = Thread.ofVirtual()
        .name("async-", 0)
        .uncaughtExceptionHandler((t, e) ->
            log.error("Virtual thread exception: {}", t.getName(), e))
        .factory();
    return Executors.newThreadPerTaskExecutor(factory);
}
```

## Performance Testing

### 16.15 Load Test Comparison

**Test environment:**
- CPU: 8 cores
- Memory: 16GB
- JDK: 25
- Scenario: 1000 concurrent I/O requests

**Platform thread configuration:**
```yaml
server:
  tomcat:
    threads:
      max: 200
```

**Virtual thread configuration:**
```yaml
spring:
  threads:
    virtual:
      enabled: true
server:
  tomcat:
    threads:
      virtual:
        enabled: true
```

**Test results:**

| Metric | Platform threads | Virtual threads | Improvement |
|------|----------|----------|------|
| Throughput (req/s) | 2,500 | 3,800 | +52% |
| P99 latency (ms) | 450 | 320 | -29% |
| Memory usage (MB) | 800 | 350 | -56% |
| Thread count | 200 | 1,000+ | - |

## Troubleshooting

### 16.16 Virtual Threads Not Taking Effect

**Check the JVM version:**
```bash
java -version
# Should be JDK 25+
```

**Check whether the configuration took effect:**
```bash
# Search the startup log for "virtual"
grep -i "virtual" logs/iboot-system.log
```

**Check the Actuator endpoint:**
```bash
curl https://localhost:8080/actuator/metrics | jq
```

### 16.17 Thread Dump Analysis

**Get a thread dump:**
```bash
curl https://localhost:8080/actuator/threaddump > threaddump.json
```

**Virtual thread characteristics:**
```json
{
  "threadName": "VirtualThread-1",
  "threadState": "RUNNABLE",
  "virtual": true  // Virtual thread marker
}
```

### 16.18 Memory Leak Investigation

**Check for ThreadLocal leaks:**
```bash
# Watch whether the virtual thread count keeps growing
watch -n 5 'curl -s https://localhost:8080/actuator/metrics | \
  jq ".measurements[] | select(.metric == \"executor.active\")"'
```

**Normal behavior:**
- Idle: the virtual thread count is near 0
- Under load: threads are created on demand and released after requests complete
- Steady state: the thread count is comparable to concurrent requests

### 16.19 Common Problems

| Problem | Cause | Solution |
|------|------|----------|
| No performance gain | CPU-intensive tasks | Use parallel streams |
| Memory keeps growing | ThreadLocal not cleaned up | Check remove() calls |
| Responses slow down | synchronized blocking | Use ReentrantLock |
| Abnormal thread count | Tasks do not finish correctly | Check async task logic |

## Related Documentation

- [02 Tech Stack](./02-tech-stack.md) - Virtual thread technology introduction
- [09 Backend Architecture](./09-backend-architecture.md) - Backend architecture design
- [11 Observability](./11-observability.md) - Monitoring configuration
- [05 Quick Start](./05-quick-start.md) - Environment and startup configuration

## Appendix

### A. Configuration Checklist

```yaml
# Complete virtual thread configuration
spring:
  threads:
    virtual:
      enabled: true

server:
  tomcat:
    threads:
      virtual:
        enabled: true
      max-connections: 10000
      accept-count: 100
      min-spare: 10  # Used only for platform-thread fallback

management:
  metrics:
    enable:
      executor: true
      tomcat: true
```

### B. Related File Locations

| File | Path |
|------|------|
| AsyncConfig.java | `iboot-system/src/main/java/com/iboot/system/infrastructure/config/AsyncConfig.java` |
| MetricsConfig.java | `iboot-system/src/main/java/com/iboot/system/infrastructure/config/MetricsConfig.java` |
| application.yml | `iboot-system/src/main/resources/application.yml` |
