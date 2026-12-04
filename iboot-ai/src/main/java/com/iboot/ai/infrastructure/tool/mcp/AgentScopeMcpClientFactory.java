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

import com.iboot.ai.domain.mcp.McpServer;
import com.iboot.ai.domain.mcp.McpTransport;
import com.iboot.ai.infrastructure.config.McpProperties;
import io.agentscope.core.tool.mcp.McpClientBuilder;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import org.springframework.stereotype.Component;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Consumer;

/**
 * 基于 AgentScope 的 MCP 客户端工厂。
 *
 * <p>只创建 SSE 或 Streamable HTTP 客户端，不提供 stdio 入口；连接禁止跟随重定向，
 * 建连与初始化均受配置超时约束。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class AgentScopeMcpClientFactory implements McpClientFactory {

    private final McpProperties properties;

    /**
     * 创建工厂。
     *
     * @param properties MCP 配置
     */
    public AgentScopeMcpClientFactory(McpProperties properties) {
        this.properties = properties;
    }

    @Override
    public McpClientWrapper create(McpServer server, String token) {
        Duration connectTimeout = Duration.ofSeconds(Math.max(1, properties.getConnectTimeoutSeconds()));
        Duration requestTimeout = Duration.ofSeconds(Math.max(1, server.requestTimeoutSeconds()));
        Consumer<HttpClient.Builder> http = builder -> builder
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(connectTimeout);
        McpClientBuilder builder = McpClientBuilder.create(server.name())
                .timeout(requestTimeout)
                .initializationTimeout(connectTimeout)
                .headers(server.headers());
        if (server.hasAuthentication()) {
            String prefix = server.authPrefix() == null ? "" : server.authPrefix();
            builder.header(server.authHeaderName(), prefix + token);
        }
        if (server.transport() == McpTransport.STREAMABLE_HTTP) {
            builder.streamableHttpTransport(server.url()).customizeStreamableHttpClient(http);
        } else {
            builder.sseTransport(server.url()).customizeSseClient(http);
        }
        McpClientWrapper client = builder.buildAsync().block(connectTimeout);
        if (client == null) {
            throw new IllegalStateException("MCP 客户端创建失败：" + server.name());
        }
        return client;
    }
}
