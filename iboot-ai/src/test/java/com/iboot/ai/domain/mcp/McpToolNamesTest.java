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

package com.iboot.ai.domain.mcp;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link McpToolNames} 约束测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpToolNamesTest {

    /**
     * 合法服务名与 HTTP(S) 地址通过。
     */
    @Test
    void acceptsValidNameAndUrl() {
        McpToolNames.validateServerName("fake-server");
        McpToolNames.validateUrl("https://example.com/sse");
        McpToolNames.validateUrl("http://127.0.0.1:8080/sse");
        assertThat(McpTransport.valueOf("SSE")).isEqualTo(McpTransport.SSE);
        assertThat(McpTransport.valueOf("STREAMABLE_HTTP")).isEqualTo(McpTransport.STREAMABLE_HTTP);
    }

    /**
     * 非法服务名、stdio 与非 HTTP(S) 地址被拒绝。
     */
    @Test
    void rejectsInvalidNameUrlAndTransport() {
        assertThatThrownBy(() -> McpToolNames.validateServerName("Bad Name"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> McpTransport.valueOf("STDIO"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> McpToolNames.validateUrl("file:///tmp/tool"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> McpToolNames.validateUrl("https://user:pass@example.com/sse"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> McpToolNames.validateUrl("https://example.com/sse#frag"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 认证令牌不能写入普通请求头。
     */
    @Test
    void rejectsSensitiveHeadersAndIncompleteAuth() {
        assertThatThrownBy(() -> McpToolNames.validateHeaders(Map.of("Authorization", "Bearer x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> McpToolNames.validateAuth("Authorization", "", "Bearer "))
                .isInstanceOf(IllegalArgumentException.class);
        McpToolNames.validateAuth("Authorization", "MCP_TOKEN", "Bearer ");
        McpToolNames.validateAuth(null, null, null);
    }

    /**
     * 工具名归一化并带服务前缀。
     */
    @Test
    void buildsExposedToolName() {
        assertThat(McpToolNames.exposedName("fake", "echo")).isEqualTo("mcp__fake__echo");
        assertThat(McpToolNames.exposedName("fake", "a/b c")).isEqualTo("mcp__fake__a_b_c");
        assertThatThrownBy(() -> McpToolNames.exposedName("fake", "x".repeat(100)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 工具集合中的空名称被拒绝。
     */
    @Test
    void rejectsBlankToolName() {
        assertThatThrownBy(() -> McpToolNames.validateToolNames(Set.of(" ")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
