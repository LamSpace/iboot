/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.iboot.ai.infrastructure.tool.mcp;

import com.iboot.ai.domain.agent.AgentTool;
import com.iboot.ai.domain.mcp.McpServer;
import com.iboot.ai.domain.mcp.McpToolDescriptor;
import com.iboot.ai.infrastructure.config.McpProperties;
import com.iboot.ai.infrastructure.persistence.AiMcpServerRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * MCP 服务运行期注册表。
 *
 * <p>按数据库中的启用服务建立连接、发现工具并注册到 {@link AgentToolRegistry}。每个服务一把锁，
 * 管理端刷新与健康检查不会并发；连接或初始化失败只影响该服务，启动与普通对话不受影响。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.mcp", name = "enabled", havingValue = "true")
public class McpServerRegistry implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(McpServerRegistry.class);

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final AiMcpServerRepository repository;

    private final AgentToolRegistry tools;

    private final McpClientFactory clientFactory;

    private final McpProperties properties;

    private final ToolResultTrimmer trimmer;

    private final Environment environment;

    private final Map<Long, ServerRuntime> runtimes = new ConcurrentHashMap<>();

    private final Map<Long, ReentrantLock> locks = new ConcurrentHashMap<>();

    /**
     * 创建注册表。
     *
     * @param repository    服务仓储
     * @param tools         工具注册表
     * @param clientFactory 客户端工厂
     * @param properties    MCP 配置
     * @param trimmer       工具结果裁剪器
     * @param environment   配置环境，用于解析认证环境变量
     */
    public McpServerRegistry(AiMcpServerRepository repository, AgentToolRegistry tools,
                             McpClientFactory clientFactory, McpProperties properties,
                             ToolResultTrimmer trimmer, Environment environment) {
        this.repository = repository;
        this.tools = tools;
        this.clientFactory = clientFactory;
        this.properties = properties;
        this.trimmer = trimmer;
        this.environment = environment;
    }

    /**
     * 启动时加载所有启用服务；单个失败不阻断启动。
     *
     * @param args 启动参数
     */
    @Override
    public void run(ApplicationArguments args) {
        refreshAll();
    }

    /**
     * 定时健康检查。
     */
    @Scheduled(fixedDelayString = "#{${iboot.ai.mcp.health-interval-seconds:60} <= 0"
            + " ? 86400000 : ${iboot.ai.mcp.health-interval-seconds:60} * 1000}")
    public void healthCheck() {
        if (properties.getHealthIntervalSeconds() <= 0) {
            return;
        }
        refreshAll();
    }

    /**
     * 刷新全部启用服务。
     */
    public void refreshAll() {
        for (McpServer server : repository.findEnabled()) {
            try {
                refresh(server.id());
            } catch (RuntimeException e) {
                log.warn("刷新 MCP 服务失败：{} {}", server.name(), e.getMessage());
            }
        }
    }

    /**
     * 刷新指定服务。
     *
     * @param id 服务 ID
     * @return 刷新后的服务；不存在时为空
     */
    public Optional<McpServer> refresh(long id) {
        ReentrantLock lock = locks.computeIfAbsent(id, key -> new ReentrantLock());
        lock.lock();
        try {
            McpServer server = repository.findById(id).orElse(null);
            if (server == null) {
                remove(id);
                return Optional.empty();
            }
            if (!server.enabled()) {
                unregister(server);
                closeRuntime(id);
                return Optional.of(server);
            }
            McpClientWrapper client = null;
            try {
                String token = resolveToken(server);
                client = clientFactory.create(server, token);
                client.initialize().block(connectTimeout());
                List<McpSchema.Tool> discovered = client.listTools().block(requestTimeout(server));
                List<McpToolDescriptor> descriptors = descriptors(discovered == null ? List.of() : discovered);
                ensureSnapshotSize(descriptors);
                List<AgentTool> adapters = adapters(server, descriptors, client);
                try {
                    tools.replaceDynamic(server.name(), adapters);
                } catch (IllegalArgumentException e) {
                    throw new ToolConflictException(e);
                }
                LocalDateTime now = LocalDateTime.now();
                repository.updateDiscovery(id, descriptors, now, now);
                ServerRuntime previous = runtimes.put(id, new ServerRuntime(server.name(), client));
                close(previous);
                return repository.findById(id);
            } catch (ToolConflictException e) {
                close(client);
                markFailed(id, e);
                return repository.findById(id);
            } catch (RuntimeException e) {
                close(client);
                unregister(server);
                closeRuntime(id);
                markFailed(id, e);
                return repository.findById(id);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * 移除并关闭指定服务。
     *
     * @param id 服务 ID
     */
    public void remove(long id) {
        ServerRuntime runtime = runtimes.get(id);
        repository.findById(id).ifPresentOrElse(this::unregister, () -> {
            if (runtime != null) {
                tools.removeDynamic(runtime.serverName());
            }
        });
        closeRuntime(id);
        locks.remove(id);
    }

    /**
     * 关闭全部 MCP 客户端。
     */
    @PreDestroy
    public void close() {
        new ArrayList<>(runtimes.keySet()).forEach(this::closeRuntime);
        runtimes.clear();
    }

    private List<AgentTool> adapters(McpServer server, List<McpToolDescriptor> descriptors,
                                     McpClientWrapper client) {
        List<AgentTool> adapters = new ArrayList<>();
        for (McpToolDescriptor descriptor : descriptors) {
            if (!server.allowedTools().contains(descriptor.name())) {
                continue;
            }
            try {
                adapters.add(McpAgentTool.create(server.name(), descriptor,
                        server.readOnlyTools().contains(descriptor.name()), client,
                        requestTimeout(server), trimmer, properties.getMaxToolDescriptionChars(),
                        properties.getMaxToolsJsonChars()));
            } catch (IllegalArgumentException e) {
                log.warn("跳过过大的 MCP 工具：{} {}", server.name(), descriptor.name());
            }
        }
        return adapters;
    }

    private List<McpToolDescriptor> descriptors(List<McpSchema.Tool> tools) {
        List<McpToolDescriptor> descriptors = new ArrayList<>();
        for (McpSchema.Tool tool : tools) {
            descriptors.add(new McpToolDescriptor(tool.name(),
                    tool.description() == null ? "" : tool.description(), schema(tool.inputSchema())));
        }
        return List.copyOf(descriptors);
    }

    private Map<String, Object> schema(McpSchema.JsonSchema schema) {
        if (schema == null) {
            return Map.of("type", "object", "properties", Map.of());
        }
        Map<String, Object> value = new LinkedHashMap<>();
        if (schema.type() != null) {
            value.put("type", schema.type());
        }
        if (schema.properties() != null && !schema.properties().isEmpty()) {
            value.put("properties", schema.properties());
        }
        if (schema.required() != null && !schema.required().isEmpty()) {
            value.put("required", schema.required());
        }
        if (schema.additionalProperties() != null) {
            value.put("additionalProperties", schema.additionalProperties());
        }
        if (schema.defs() != null && !schema.defs().isEmpty()) {
            value.put("$defs", schema.defs());
        }
        if (schema.definitions() != null && !schema.definitions().isEmpty()) {
            value.put("definitions", schema.definitions());
        }
        return value;
    }

    private void ensureSnapshotSize(List<McpToolDescriptor> descriptors) {
        int chars = MAPPER.writeValueAsString(descriptors).length();
        if (chars > properties.getMaxToolsJsonChars()) {
            throw new IllegalArgumentException("MCP 工具快照超过大小上限：" + chars);
        }
    }

    private String resolveToken(McpServer server) {
        if (!server.hasAuthentication()) {
            return null;
        }
        String token = environment.getProperty(server.authEnvVar());
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("MCP 认证环境变量缺失：" + server.authEnvVar());
        }
        return token;
    }

    private void markFailed(long id, RuntimeException error) {
        String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        repository.markCheckFailed(id, LocalDateTime.now(), message);
        log.warn("MCP 服务刷新失败：{}", message);
    }

    private void unregister(McpServer server) {
        tools.removeDynamic(server.name());
    }

    private void closeRuntime(long id) {
        close(runtimes.remove(id));
    }

    private void close(ServerRuntime runtime) {
        if (runtime != null) {
            close(runtime.client());
        }
    }

    private void close(McpClientWrapper client) {
        if (client != null) {
            try {
                client.close();
            } catch (RuntimeException e) {
                log.debug("关闭 MCP 客户端失败：{}", e.getMessage());
            }
        }
    }

    private Duration connectTimeout() {
        return Duration.ofSeconds(Math.max(1, properties.getConnectTimeoutSeconds()));
    }

    private Duration requestTimeout(McpServer server) {
        return Duration.ofSeconds(Math.max(1, server.requestTimeoutSeconds()));
    }

    /**
     * 一次成功注册的运行时快照。
     *
     * @param serverName 服务名
     * @param client     客户端
     */
    private record ServerRuntime(String serverName, McpClientWrapper client) {
    }

    /**
     * 动态工具冲突，保留旧工具集。
     */
    private static final class ToolConflictException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private ToolConflictException(RuntimeException cause) {
            super(cause.getMessage(), cause);
        }
    }
}
