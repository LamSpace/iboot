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

import java.util.Map;

/**
 * MCP 工具描述快照。
 *
 * <p>来自服务端 {@code tools/list}，保存名称、描述与输入 Schema；是否注册、是否只读由管理员配置决定。
 *
 * @param name        原始工具名
 * @param description 工具描述
 * @param inputSchema 输入 JSON Schema
 * @author iBoot Team
 * @since 1.0.0
 */
public record McpToolDescriptor(String name,
                                String description,
                                Map<String, Object> inputSchema) {

    /**
     * 规范化输入 Schema，避免空值。
     */
    public McpToolDescriptor {
        inputSchema = inputSchema == null ? Map.of() : Map.copyOf(inputSchema);
    }
}
