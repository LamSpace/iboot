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

package com.iboot.ai.application.service.agentgraph;

import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agent.AgentTool;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeType;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 工具节点处理器。
 *
 * <p>只读工具直接以调用者身份执行；写工具不执行，返回待确认动作，由图级确认路径执行。
 * 工具结果按 {@code max-output-chars} 裁剪后进入检查点。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "graph.enabled"}, havingValue = "true")
public class AgentGraphToolNodeHandler implements AgentGraphNodeHandler {

    private final AgentToolRegistry tools;

    private final int maxOutputChars;

    /**
     * 创建工具节点处理器。
     *
     * @param tools      工具注册表
     * @param properties AI 配置
     */
    public AgentGraphToolNodeHandler(AgentToolRegistry tools, AiProperties properties) {
        this.tools = tools;
        this.maxOutputChars = Math.max(1, properties.getAgent().getGraph().getMaxOutputChars());
    }

    @Override
    public AgentGraphNodeType type() {
        return AgentGraphNodeType.TOOL;
    }

    @Override
    public AgentGraphNodeResult execute(AgentContext context, AgentGraphRun run, AgentGraphNode node) {
        AgentTool tool = tools.find(node.toolName()).orElse(null);
        if (tool == null) {
            return AgentGraphNodeResult.failed("tool_unavailable", false);
        }
        if (!context.hasPermission(tool.requiredPermission())) {
            return AgentGraphNodeResult.failed("permission_denied", false);
        }
        if (!tool.readOnly()) {
            return AgentGraphNodeResult.pending(node.toolName(), node.arguments());
        }
        ToolOutcome outcome = tool.execute(context, node.arguments());
        return switch (outcome.status()) {
            case OK -> AgentGraphNodeResult.completed(truncate(outcome.content()), null);
            case DENIED -> AgentGraphNodeResult.failed("permission_denied", false);
            case PENDING -> AgentGraphNodeResult.failed("approval_bypass", false);
            case FAILED -> AgentGraphNodeResult.failed("tool_failed", node.retryable());
        };
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxOutputChars ? text : text.substring(0, maxOutputChars) + "…(已截断)";
    }
}
