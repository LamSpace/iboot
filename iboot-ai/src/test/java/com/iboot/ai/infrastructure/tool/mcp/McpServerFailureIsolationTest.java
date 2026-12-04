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
import com.iboot.ai.support.FakeMcpServer;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MCP 故障隔离与恢复测试。
 *
 * <p>验证服务停止后工具注销、本地工具不受影响，以及服务恢复后重新注册。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpServerFailureIsolationTest {

    /**
     * 停服注销 MCP 工具但保留本地工具，恢复后重新注册。
     */
    @Test
    void outageIsolatesMcpToolsAndRecovers() {
        FakeMcpServer first = FakeMcpServer.start();
        AgentToolRegistry tools = new AgentToolRegistry(List.of(new LocalTool()));
        AiMcpServerRepository repository = mock(AiMcpServerRepository.class);
        McpProperties properties = new McpProperties();
        properties.setEnabled(true);
        properties.setConnectTimeoutSeconds(1);
        properties.setMaxToolsJsonChars(100_000);
        properties.setMaxToolDescriptionChars(1_000);
        McpServerRegistry registry = new McpServerRegistry(repository, tools,
                new AgentScopeMcpClientFactory(properties), properties,
                new ToolResultTrimmer(new AiProperties()), mock(Environment.class));
        when(repository.findById(1L)).thenReturn(Optional.of(server(first)));
        FakeMcpServer second = null;
        try {
            registry.refresh(1L);
            assertThat(tools.find("mcp__fake__echo")).isPresent();
            assertThat(tools.find("local_tool")).isPresent();

            first.stop();
            registry.refresh(1L);

            assertThat(tools.find("mcp__fake__echo")).isEmpty();
            assertThat(tools.find("local_tool")).isPresent();
            verify(repository).markCheckFailed(eq(1L), any(), any(String.class));

            second = FakeMcpServer.start();
            when(repository.findById(1L)).thenReturn(Optional.of(server(second)));
            registry.refresh(1L);

            assertThat(tools.find("mcp__fake__echo")).isPresent();
        } finally {
            registry.close();
            first.stop();
            if (second != null) {
                second.stop();
            }
        }
    }

    private McpServer server(FakeMcpServer fake) {
        return new McpServer(1L, "fake", fake.sseUrl(), McpTransport.SSE, true, Map.of(),
                null, null, null, Set.of("echo"), Set.of("echo"), List.of(),
                null, null, null, 2, "admin", null, null);
    }

    /**
     * 本地只读工具。
     */
    private record LocalTool() implements AgentTool {

        @Override
        public String name() {
            return "local_tool";
        }

        @Override
        public String description() {
            return "local";
        }

        @Override
        public Map<String, Object> parameterSchema() {
            return Map.of("type", "object");
        }

        @Override
        public boolean readOnly() {
            return true;
        }

        @Override
        public String requiredPermission() {
            return "ai:mcp:use";
        }

        @Override
        public ToolOutcome execute(AgentContext context, Map<String, Object> arguments) {
            return ToolOutcome.ok("local");
        }
    }
}
