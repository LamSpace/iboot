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

import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MCP 客户端并发 spike。
 *
 * <p>验证同一个 {@link McpClientWrapper} 在虚拟线程并发调用、每次新建参数表与 Toolkit 时不会串扰。
 * 这是 A2 上线前必须通过的前置检查。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpClientConcurrencyTest {

    /**
     * 共享客户端在 32 个虚拟线程 × 50 次调用下返回各自的结果。
     *
     * @throws Exception 任务执行失败时抛出
     */
    @Test
    void sharesClientAcrossVirtualThreads() throws Exception {
        EchoClient client = new EchoClient();
        List<Future<String>> futures = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int thread = 0; thread < 32; thread++) {
                for (int call = 0; call < 50; call++) {
                    String expected = "t" + thread + "-" + call;
                    futures.add(executor.submit(() -> invoke(client, expected)));
                }
            }
            int index = 0;
            for (int thread = 0; thread < 32; thread++) {
                for (int call = 0; call < 50; call++) {
                    assertThat(futures.get(index++).get(10, TimeUnit.SECONDS))
                            .isEqualTo("t" + thread + "-" + call);
                }
            }
        }
    }

    private String invoke(EchoClient client, String text) {
        new Toolkit();
        Map<String, Object> arguments = new HashMap<>();
        arguments.put("text", text);
        McpSchema.CallToolResult result = client.callTool("echo", arguments).block(Duration.ofSeconds(5));
        assertThat(result).isNotNull();
        McpSchema.TextContent content = (McpSchema.TextContent) result.content().getFirst();
        return content.text();
    }

    /**
     * 只回显参数的假 MCP 客户端。
     */
    private static final class EchoClient extends McpClientWrapper {

        private EchoClient() {
            super("echo");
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
            return Mono.fromCallable(() -> new McpSchema.CallToolResult(
                    List.of(new McpSchema.TextContent(String.valueOf(arguments.get("text")))), false));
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
