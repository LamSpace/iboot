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

import com.iboot.ai.support.FakeMcpServer;
import io.agentscope.core.tool.mcp.McpClientBuilder;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AgentScope MCP SSE 客户端与假服务的 spike 测试。
 *
 * <p>确认测试选型可完成 initialize → tools/list → tools/call；后续集成测试复用同一假服务。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpSseSpikeTest {

    /**
     * 完成一次发现与调用。
     */
    @Test
    void discoversAndCallsToolOverSse() {
        FakeMcpServer server = FakeMcpServer.start();
        McpClientWrapper client = null;
        try {
            client = McpClientBuilder.create("fake")
                    .sseTransport(server.sseUrl())
                    .timeout(Duration.ofSeconds(5))
                    .initializationTimeout(Duration.ofSeconds(5))
                    .buildAsync().block(Duration.ofSeconds(5));
            assertThat(client).isNotNull();
            client.initialize().block(Duration.ofSeconds(5));

            List<McpSchema.Tool> tools = client.listTools().block(Duration.ofSeconds(5));
            assertThat(tools).extracting(McpSchema.Tool::name)
                    .containsExactlyInAnyOrder("echo", "write_note");

            McpSchema.CallToolResult result = client.callTool("echo", Map.of("text", "hello"))
                    .block(Duration.ofSeconds(5));
            assertThat(result).isNotNull();
            assertThat(result.isError()).isFalse();
            assertThat(((McpSchema.TextContent) result.content().getFirst()).text())
                    .isEqualTo("echo:hello");
        } finally {
            if (client != null) {
                client.close();
            }
            server.stop();
        }
    }
}
