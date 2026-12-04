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
import com.iboot.ai.domain.agent.ApprovalGrant;
import com.iboot.ai.domain.agent.PendingAction;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.domain.mcp.McpToolDescriptor;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.tool.ToolArguments;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link McpAgentTool} 的单元测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpAgentToolTest {

    private static final McpToolDescriptor ECHO = new McpToolDescriptor("echo", "回显文本",
            Map.of("type", "object", "properties", Map.of("text", Map.of("type", "string")),
                    "required", List.of("text")));

    private final ToolResultTrimmer trimmer = new ToolResultTrimmer(new AiProperties());

    /**
     * 未显式放行只读时，即使服务自报只读也必须进入待确认。
     */
    @Test
    void defaultsToWriteAndRequestsConfirmation() {
        FakeClient client = new FakeClient(() -> Mono.just(text("echo:hi")));
        McpAgentTool tool = tool(client, false, Duration.ofSeconds(1));
        AtomicReference<PendingAction> pending = new AtomicReference<>();
        AgentContext context = context(Set.of("ai:mcp:use"), null, pending::set);

        ToolOutcome outcome = tool.execute(context, Map.of("text", "hi"));

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.PENDING);
        assertThat(pending.get()).isNotNull();
        assertThat(pending.get().toolName()).isEqualTo("mcp__fake__echo");
        assertThat(client.calls()).isZero();
    }

    /**
     * 管理员显式放行后只读调用直接执行。
     */
    @Test
    void callsDirectlyWhenExplicitlyReadOnly() {
        FakeClient client = new FakeClient(() -> Mono.just(text("echo:hi")));
        McpAgentTool tool = tool(client, true, Duration.ofSeconds(1));

        ToolOutcome outcome = tool.execute(context(Set.of("ai:mcp:use"), null, action -> { }),
                Map.of("text", "hi"));

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.OK);
        assertThat(outcome.content()).contains("echo:hi");
        assertThat(client.calls()).isEqualTo(1);
    }

    /**
     * 缺少 ai:mcp:use 时不发起调用。
     */
    @Test
    void deniesWithoutPermission() {
        FakeClient client = new FakeClient(() -> Mono.just(text("echo:hi")));
        McpAgentTool tool = tool(client, true, Duration.ofSeconds(1));

        ToolOutcome outcome = tool.execute(context(Set.of(), null, action -> { }), Map.of());

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.DENIED);
        assertThat(client.calls()).isZero();
    }

    /**
     * 参数摘要匹配的一次性授权可以放行写工具。
     */
    @Test
    void executesWriteWithMatchingGrant() {
        FakeClient client = new FakeClient(() -> Mono.just(text("noted:hi")));
        McpAgentTool tool = tool(client, false, Duration.ofSeconds(1));
        Map<String, Object> arguments = Map.of("text", "hi");
        ApprovalGrant grant = new ApprovalGrant("mcp__fake__echo", ToolArguments.digest(arguments));

        ToolOutcome outcome = tool.execute(context(Set.of("ai:mcp:use"), grant, action -> { }),
                arguments);

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.OK);
        assertThat(client.calls()).isEqualTo(1);
    }

    /**
     * 服务返回 isError 映射为失败。
     */
    @Test
    void mapsErrorResultToFailed() {
        FakeClient client = new FakeClient(() -> Mono.just(new McpSchema.CallToolResult(
                List.of(new McpSchema.TextContent("boom")), true)));
        McpAgentTool tool = tool(client, true, Duration.ofSeconds(1));

        ToolOutcome outcome = tool.execute(context(Set.of("ai:mcp:use"), null, action -> { }), Map.of());

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.FAILED);
        assertThat(outcome.content()).contains("boom");
    }

    /**
     * 调用超时映射为失败。
     */
    @Test
    void mapsTimeoutToFailed() {
        FakeClient client = new FakeClient(Mono::never);
        McpAgentTool tool = tool(client, true, Duration.ofMillis(50));

        ToolOutcome outcome = tool.execute(context(Set.of("ai:mcp:use"), null, action -> { }), Map.of());

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.FAILED);
        assertThat(outcome.content()).contains("失败");
    }

    /**
     * 对外名称、描述与 Schema 符合约束。
     */
    @Test
    void exposesPrefixedNameAndBoundedSchema() {
        McpAgentTool tool = tool(new FakeClient(() -> Mono.just(text("x"))), true, Duration.ofSeconds(1));

        assertThat(tool.name()).isEqualTo("mcp__fake__echo");
        assertThat(tool.description()).startsWith("[MCP:fake] ");
        assertThat(tool.requiredPermission()).isEqualTo("ai:mcp:use");
        assertThat(tool.parameterSchema()).containsEntry("type", "object");
    }

    /**
     * Schema 超限时拒绝创建。
     */
    @Test
    void rejectsOversizedSchema() {
        assertThatThrownBy(() -> McpAgentTool.create("fake", ECHO, true,
                new FakeClient(() -> Mono.just(text("x"))), Duration.ofSeconds(1), trimmer, 100, 5))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private McpAgentTool tool(McpClientWrapper client, boolean readOnly, Duration timeout) {
        return McpAgentTool.create("fake", ECHO, readOnly, client, timeout, trimmer, 500, 10_000);
    }

    private AgentContext context(Set<String> permissions, ApprovalGrant grant,
                                 com.iboot.ai.domain.agent.PendingActionSink sink) {
        return new AgentContext(1L, "token", permissions, 1L, grant, sink);
    }

    private McpSchema.CallToolResult text(String value) {
        return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent(value)), false);
    }

    /**
     * 可注入结果的假客户端。
     */
    private static final class FakeClient extends McpClientWrapper {

        private final Supplier<Mono<McpSchema.CallToolResult>> result;

        private final AtomicInteger calls = new AtomicInteger();

        private FakeClient(Supplier<Mono<McpSchema.CallToolResult>> result) {
            super("fake");
            this.result = result;
        }

        private int calls() {
            return calls.get();
        }

        @Override
        public Mono<Void> initialize() {
            return Mono.empty();
        }

        @Override
        public Mono<List<McpSchema.Tool>> listTools() {
            return Mono.just(List.of());
        }

        @Override
        public Mono<McpSchema.CallToolResult> callTool(String name, Map<String, Object> arguments) {
            calls.incrementAndGet();
            return result.get();
        }

        @Override
        public Mono<McpSchema.CallToolResult> callTool(String name, Map<String, Object> arguments,
                                                       Map<String, Object> meta) {
            return callTool(name, arguments);
        }

        @Override
        public void close() {
            // 无资源
        }
    }
}
