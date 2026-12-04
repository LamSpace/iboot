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

import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agent.AgentTool;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.domain.mcp.McpServer;
import com.iboot.ai.domain.mcp.McpTransport;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.config.McpProperties;
import com.iboot.ai.infrastructure.persistence.AiMcpServerRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link McpServerRegistry} 的单元测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpServerRegistryTest {

    private static final long SERVER_ID = 7L;

    private AiMcpServerRepository repository;

    private AgentToolRegistry tools;

    private FakeFactory factory;

    private McpServerRegistry registry;

    private McpProperties properties;

    @BeforeEach
    void setUp() {
        repository = mock(AiMcpServerRepository.class);
        tools = new AgentToolRegistry(List.of());
        factory = new FakeFactory();
        properties = new McpProperties();
        properties.setEnabled(true);
        properties.setConnectTimeoutSeconds(1);
        properties.setMaxToolsJsonChars(100_000);
        properties.setMaxToolDescriptionChars(1_000);
        Environment environment = mock(Environment.class);
        when(environment.getProperty("MCP_TOKEN")).thenReturn("secret");
        registry = new McpServerRegistry(repository, tools, factory, properties,
                new ToolResultTrimmer(new AiProperties()), environment);
    }

    /**
     * 只注册允许工具，并按管理员清单决定只读。
     */
    @Test
    void registersAllowedToolsAndReadOnlySubset() {
        McpServer server = server(true, Set.of("echo", "write_note"), Set.of("echo"));
        when(repository.findById(SERVER_ID)).thenReturn(Optional.of(server));
        factory.tools = List.of(tool("echo"), tool("write_note"), tool("other"));

        registry.refresh(SERVER_ID);

        assertThat(tools.find("mcp__fake__echo")).isPresent();
        assertThat(tools.find("mcp__fake__write_note")).isPresent();
        assertThat(tools.find("mcp__fake__other")).isEmpty();
        assertThat(tools.find("mcp__fake__echo").orElseThrow().readOnly()).isTrue();
        assertThat(tools.find("mcp__fake__write_note").orElseThrow().readOnly()).isFalse();
        assertThat(factory.tokens).containsExactly("secret");
        verify(repository).updateDiscovery(eq(SERVER_ID), any(), any(), any());
    }

    /**
     * 连接失败注销旧工具并记录错误。
     */
    @Test
    void failureRemovesPreviousTools() {
        McpServer server = server(true, Set.of("echo"), Set.of());
        when(repository.findById(SERVER_ID)).thenReturn(Optional.of(server));
        factory.tools = List.of(tool("echo"));
        registry.refresh(SERVER_ID);
        assertThat(tools.find("mcp__fake__echo")).isPresent();

        factory.failure = new IllegalStateException("连接超时");
        registry.refresh(SERVER_ID);

        assertThat(tools.find("mcp__fake__echo")).isEmpty();
        verify(repository).markCheckFailed(eq(SERVER_ID), any(), eq("连接超时"));
    }

    /**
     * 工具名冲突时保留上一次成功的工具集。
     */
    @Test
    void toolConflictKeepsPreviousTools() {
        McpServer server = server(true, Set.of("a/b", "a_b"), Set.of());
        when(repository.findById(SERVER_ID)).thenReturn(Optional.of(server));
        factory.tools = List.of(tool("a/b"));
        registry.refresh(SERVER_ID);
        assertThat(tools.find("mcp__fake__a_b")).isPresent();

        factory.tools = List.of(tool("a/b"), tool("a_b"));
        registry.refresh(SERVER_ID);

        assertThat(tools.find("mcp__fake__a_b")).isPresent();
        verify(repository).markCheckFailed(eq(SERVER_ID), any(), any(String.class));
    }

    /**
     * 认证环境变量缺失时失败关闭，不创建客户端。
     */
    @Test
    void missingAuthTokenFailsClosed() {
        McpServer server = server(true, Set.of("echo"), Set.of());
        server = new McpServer(server.id(), server.name(), server.url(), server.transport(), true,
                Map.of(), "Authorization", "MCP_MISSING", "Bearer ", server.allowedTools(),
                server.readOnlyTools(), List.of(), null, null, null, 30, "admin", null, null);
        when(repository.findById(SERVER_ID)).thenReturn(Optional.of(server));

        registry.refresh(SERVER_ID);

        assertThat(factory.creates.get()).isZero();
        assertThat(tools.find("mcp__fake__echo")).isEmpty();
        verify(repository).markCheckFailed(eq(SERVER_ID), any(), any(String.class));
    }

    /**
     * 停用服务时注销工具且不建立连接。
     */
    @Test
    void disabledServerRemovesTools() {
        McpServer enabled = server(true, Set.of("echo"), Set.of());
        when(repository.findById(SERVER_ID)).thenReturn(Optional.of(enabled));
        factory.tools = List.of(tool("echo"));
        registry.refresh(SERVER_ID);
        assertThat(tools.find("mcp__fake__echo")).isPresent();

        McpServer disabled = server(false, Set.of("echo"), Set.of());
        when(repository.findById(SERVER_ID)).thenReturn(Optional.of(disabled));
        registry.refresh(SERVER_ID);

        assertThat(tools.find("mcp__fake__echo")).isEmpty();
        assertThat(factory.creates.get()).isEqualTo(1);
    }

    /**
     * 关闭注册表会关闭已建立客户端。
     */
    @Test
    void closesClients() {
        when(repository.findById(SERVER_ID)).thenReturn(Optional.of(server(true, Set.of("echo"), Set.of())));
        factory.tools = List.of(tool("echo"));
        registry.refresh(SERVER_ID);

        registry.close();

        assertThat(factory.closes.get()).isEqualTo(1);
    }

    private McpServer server(boolean enabled, Set<String> allowed, Set<String> readOnly) {
        return new McpServer(SERVER_ID, "fake", "https://example.com/sse", McpTransport.SSE, enabled,
                Map.of(), "Authorization", "MCP_TOKEN", "Bearer ", allowed, readOnly, List.of(),
                null, null, null, 30, "admin", null, null);
    }

    private McpSchema.Tool tool(String name) {
        return McpSchema.Tool.builder()
                .name(name)
                .description(name)
                .inputSchema(new McpSchema.JsonSchema("object", Map.of(), List.of(), null, null, null))
                .build();
    }

    /**
     * 可注入工具与失败的客户端工厂。
     */
    private static final class FakeFactory implements McpClientFactory {

        private List<McpSchema.Tool> tools = List.of();

        private RuntimeException failure;

        private final AtomicInteger creates = new AtomicInteger();

        private final AtomicInteger closes = new AtomicInteger();

        private final List<String> tokens = new ArrayList<>();

        @Override
        public McpClientWrapper create(McpServer server, String token) {
            creates.incrementAndGet();
            tokens.add(token);
            if (failure != null) {
                throw failure;
            }
            return new FakeClient(tools, closes);
        }
    }

    /**
     * 假 MCP 客户端。
     */
    private static final class FakeClient extends McpClientWrapper {

        private final List<McpSchema.Tool> tools;

        private final AtomicInteger closes;

        private FakeClient(List<McpSchema.Tool> tools, AtomicInteger closes) {
            super("fake");
            this.tools = tools;
            this.closes = closes;
        }

        @Override
        public Mono<Void> initialize() {
            return Mono.empty();
        }

        @Override
        public Mono<List<McpSchema.Tool>> listTools() {
            return Mono.just(tools);
        }

        @Override
        public Mono<McpSchema.CallToolResult> callTool(String name, Map<String, Object> arguments) {
            return Mono.just(new McpSchema.CallToolResult(List.of(new McpSchema.TextContent("ok")), false));
        }

        @Override
        public Mono<McpSchema.CallToolResult> callTool(String name, Map<String, Object> arguments,
                                                       Map<String, Object> meta) {
            return callTool(name, arguments);
        }

        @Override
        public void close() {
            closes.incrementAndGet();
        }
    }
}
