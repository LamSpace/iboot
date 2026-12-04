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
import com.iboot.ai.domain.agent.PendingAction;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.domain.mcp.McpToolDescriptor;
import com.iboot.ai.domain.mcp.McpToolNames;
import com.iboot.ai.infrastructure.tool.ToolArguments;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import io.agentscope.core.tool.mcp.McpContentConverter;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * MCP 工具的统一适配器。
 *
 * <p>把外部工具映射为 {@link AgentTool}：名称加服务前缀、Schema 转换与大小限制、描述截断；
 * 除管理员显式列入只读清单外一律按写操作处理，复用现有的待确认动作与一次性授权流程。
 * MCP 服务自报的 {@code readOnlyHint} 不参与判定，工具结果按不可信内容裁剪。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class McpAgentTool implements AgentTool {

    /**
     * MCP 工具统一要求的权限码。
     */
    public static final String PERMISSION = "ai:mcp:use";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final String serverName;

    private final String exposedName;

    private final String originalName;

    private final String description;

    private final Map<String, Object> parameterSchema;

    private final boolean readOnly;

    private final McpClientWrapper client;

    private final Duration timeout;

    private final ToolResultTrimmer trimmer;

    private McpAgentTool(String serverName, McpToolDescriptor descriptor, boolean readOnly,
                         McpClientWrapper client, Duration timeout, ToolResultTrimmer trimmer,
                         int maxDescriptionChars, int maxSchemaChars) {
        this.serverName = serverName;
        this.exposedName = McpToolNames.exposedName(serverName, descriptor.name());
        this.originalName = descriptor.name();
        this.description = description(serverName, descriptor.description(), maxDescriptionChars);
        this.parameterSchema = schema(descriptor.inputSchema());
        this.readOnly = readOnly;
        this.client = client;
        this.timeout = timeout;
        this.trimmer = trimmer;
        int schemaChars = MAPPER.writeValueAsString(parameterSchema).length();
        if (schemaChars > maxSchemaChars) {
            throw new IllegalArgumentException("MCP 工具 Schema 超过大小上限：" + exposedName);
        }
    }

    /**
     * 创建 MCP 工具。
     *
     * @param serverName          服务名
     * @param descriptor          工具描述
     * @param readOnly            管理员是否显式放行只读
     * @param client              MCP 客户端
     * @param timeout             调用超时
     * @param trimmer             结果裁剪器
     * @param maxDescriptionChars 描述上限
     * @param maxSchemaChars      Schema 上限
     * @return 工具适配器
     * @throws IllegalArgumentException 名称或 Schema 超限时抛出
     */
    public static McpAgentTool create(String serverName, McpToolDescriptor descriptor, boolean readOnly,
                                      McpClientWrapper client, Duration timeout,
                                      ToolResultTrimmer trimmer, int maxDescriptionChars,
                                      int maxSchemaChars) {
        return new McpAgentTool(serverName, descriptor, readOnly, client, timeout, trimmer,
                maxDescriptionChars, maxSchemaChars);
    }

    @Override
    public String name() {
        return exposedName;
    }

    @Override
    public String description() {
        return description;
    }

    @Override
    public Map<String, Object> parameterSchema() {
        return parameterSchema;
    }

    @Override
    public boolean readOnly() {
        return readOnly;
    }

    @Override
    public String requiredPermission() {
        return PERMISSION;
    }

    @Override
    public ToolOutcome execute(AgentContext context, Map<String, Object> arguments) {
        if (!context.hasPermission(PERMISSION)) {
            return ToolOutcome.denied("当前用户没有执行该操作所需的权限：" + PERMISSION);
        }
        Map<String, Object> safeArguments = arguments == null ? Map.of() : arguments;
        if (!readOnly) {
            String digest = ToolArguments.digest(safeArguments);
            if (context.grant() == null || !context.grant().matches(exposedName, digest)) {
                if (context.pendingSink() != null) {
                    context.pendingSink().submit(new PendingAction(exposedName,
                            ToolArguments.canonicalJson(safeArguments), digest));
                }
                return ToolOutcome.pending("MCP 工具 " + exposedName + " 等待用户确认；确认前不会发起调用。");
            }
        }
        try {
            McpSchema.CallToolResult result = client.callTool(originalName, safeArguments).block(timeout);
            if (result == null) {
                return ToolOutcome.failed("MCP 工具没有返回结果");
            }
            String text = text(result);
            if (Boolean.TRUE.equals(result.isError())) {
                return ToolOutcome.failed(trimmer.trim(text));
            }
            return ToolOutcome.ok(trimmer.trim(text));
        } catch (RuntimeException e) {
            return ToolOutcome.failed("MCP 工具调用失败：" + message(e));
        }
    }

    private static String text(McpSchema.CallToolResult result) {
        ToolResultBlock block = McpContentConverter.convertCallToolResult(result);
        List<String> parts = new ArrayList<>();
        for (ContentBlock content : block.getOutput()) {
            if (content instanceof TextBlock text) {
                parts.add(text.getText());
            } else {
                parts.add("[" + content.getClass().getSimpleName() + "]");
            }
        }
        if (!parts.isEmpty()) {
            return String.join("\n", parts);
        }
        if (result.structuredContent() != null) {
            try {
                return MAPPER.writeValueAsString(result.structuredContent());
            } catch (RuntimeException e) {
                return String.valueOf(result.structuredContent());
            }
        }
        return "MCP 工具未返回文本内容";
    }

    private static Map<String, Object> schema(Map<String, Object> inputSchema) {
        if (inputSchema == null || inputSchema.isEmpty()) {
            return Map.of("type", "object", "properties", Map.of());
        }
        if (!inputSchema.containsKey("type")) {
            return Map.of("type", "object", "properties", inputSchema);
        }
        return Map.copyOf(inputSchema);
    }

    private static String description(String serverName, String raw, int maxChars) {
        String text = raw == null || raw.isBlank() ? "MCP 工具" : raw.strip();
        String prefixed = "[MCP:" + serverName + "] " + text;
        return prefixed.length() > maxChars ? prefixed.substring(0, maxChars) : prefixed;
    }

    private static String message(RuntimeException error) {
        if (error.getMessage() == null || error.getMessage().isBlank()) {
            return error.getClass().getSimpleName();
        }
        return error.getMessage();
    }
}
