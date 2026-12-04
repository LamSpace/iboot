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
import com.iboot.ai.domain.agent.ApprovalGrant;
import com.iboot.ai.domain.agent.PendingAction;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.domain.mcp.McpServer;
import com.iboot.ai.domain.mcp.McpTransport;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.config.McpProperties;
import com.iboot.ai.infrastructure.persistence.AiMcpServerRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import com.iboot.ai.infrastructure.tool.ToolArguments;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import com.iboot.ai.support.FakeMcpServer;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * MCP 客户端与假服务的集成测试。
 *
 * <p>使用真实 AgentScope MCP 客户端完成发现、只读调用、写工具待确认与确认后执行。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpServerIntegrationTest {

    /**
     * 发现、只读、写确认与确认执行全链路。
     */
    @Test
    void discoversCallsAndConfirmsWriteTool() {
        FakeMcpServer mcp = FakeMcpServer.start();
        AgentToolRegistry tools = new AgentToolRegistry(List.of());
        AiMcpServerRepository repository = mock(AiMcpServerRepository.class);
        McpProperties properties = new McpProperties();
        properties.setEnabled(true);
        properties.setConnectTimeoutSeconds(5);
        properties.setMaxToolsJsonChars(100_000);
        properties.setMaxToolDescriptionChars(1_000);
        McpServerRegistry registry = new McpServerRegistry(repository, tools,
                new AgentScopeMcpClientFactory(properties), properties,
                new ToolResultTrimmer(new AiProperties()), mock(Environment.class));
        McpServer server = server(mcp);
        when(repository.findById(1L)).thenReturn(Optional.of(server));
        try {
            registry.refresh(1L);

            AgentTool echo = tools.find("mcp__fake__echo").orElseThrow();
            assertThat(echo.readOnly()).isTrue();
            AgentContext readContext = new AgentContext(1L, "t", Set.of("ai:mcp:use"), 1L,
                    null, action -> { });
            ToolOutcome read = echo.execute(readContext, Map.of("text", "hi"));
            assertThat(read.status()).isEqualTo(ToolOutcome.Status.OK);
            assertThat(read.content()).contains("echo:hi");

            AgentTool write = tools.find("mcp__fake__write_note").orElseThrow();
            assertThat(write.readOnly()).isFalse();
            AtomicReference<PendingAction> pending = new AtomicReference<>();
            Map<String, Object> arguments = Map.of("text", "note");
            ToolOutcome first = write.execute(new AgentContext(1L, "t", Set.of("ai:mcp:use"), 1L,
                    null, pending::set), arguments);
            assertThat(first.status()).isEqualTo(ToolOutcome.Status.PENDING);
            assertThat(mcp.writes()).isEmpty();

            ApprovalGrant grant = new ApprovalGrant(write.name(), ToolArguments.digest(arguments));
            ToolOutcome executed = write.execute(new AgentContext(1L, "t", Set.of("ai:mcp:use"), 1L,
                    grant, action -> { }), arguments);
            assertThat(executed.status()).isEqualTo(ToolOutcome.Status.OK);
            assertThat(mcp.writes()).containsExactly("note");
        } finally {
            registry.close();
            mcp.stop();
        }
    }

    private McpServer server(FakeMcpServer mcp) {
        return new McpServer(1L, "fake", mcp.sseUrl(), McpTransport.SSE, true, Map.of(),
                null, null, null, Set.of("echo", "write_note"), Set.of("echo"), List.of(),
                null, null, null, 5, "admin", null, null);
    }
}
