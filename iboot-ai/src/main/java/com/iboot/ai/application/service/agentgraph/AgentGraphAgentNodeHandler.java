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

import com.iboot.ai.application.service.agent.AgentRunEvent;
import com.iboot.ai.application.service.agent.AgentRunService;
import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agent.AgentDefinition;
import com.iboot.ai.domain.agent.AgentTool;
import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeType;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.persistence.AgentRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Agent 节点处理器。
 *
 * <p>按 Agent ID 解析定义，校验工具白名单全部为只读工具后，通过 {@link AgentRunService}
 * 的已解析定义重载执行；收集最终文本与子运行 ID。出现待确认事件时失败关闭，
 * 避免图级确认与 Agent 内确认嵌套。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "graph.enabled"}, havingValue = "true")
public class AgentGraphAgentNodeHandler implements AgentGraphNodeHandler {

    private final AgentRepository agents;

    private final AgentToolRegistry tools;

    private final AgentRunService runService;

    private final int maxOutputChars;

    private final Duration nodeTimeout;

    /**
     * 创建 Agent 节点处理器。
     *
     * @param agents     智能体定义仓储
     * @param tools      工具注册表
     * @param runService 智能体运行服务
     * @param properties AI 配置
     */
    public AgentGraphAgentNodeHandler(AgentRepository agents, AgentToolRegistry tools,
                                      AgentRunService runService, AiProperties properties) {
        this.agents = agents;
        this.tools = tools;
        this.runService = runService;
        this.maxOutputChars = Math.max(1, properties.getAgent().getGraph().getMaxOutputChars());
        long stepTimeout = Math.max(10L, properties.getAgent().getStepTimeoutSeconds());
        int maxSteps = Math.max(1, properties.getAgent().getMaxSteps());
        this.nodeTimeout = Duration.ofSeconds(stepTimeout * maxSteps);
    }

    @Override
    public AgentGraphNodeType type() {
        return AgentGraphNodeType.AGENT;
    }

    @Override
    public AgentGraphNodeResult execute(AgentContext context, AgentGraphRun run, AgentGraphNode node) {
        if (node.agentId() == null) {
            return AgentGraphNodeResult.failed("agent_not_found", false);
        }
        AgentDefinition agent = agents.findEnabledAgent(node.agentId()).orElse(null);
        if (agent == null) {
            return AgentGraphNodeResult.failed("agent_not_found", false);
        }
        for (String toolName : agent.toolAllowlist()) {
            AgentTool tool = tools.find(toolName).orElse(null);
            if (tool == null) {
                return AgentGraphNodeResult.failed("tool_unavailable", false);
            }
            if (!tool.readOnly()) {
                return AgentGraphNodeResult.failed("agent_write_blocked", false);
            }
        }
        List<AgentRunEvent> events;
        try {
            events = runService.stream(context, agent, conversationId(run, node), message(run))
                    .collectList()
                    .block(nodeTimeout);
        } catch (RuntimeException e) {
            return AgentGraphNodeResult.failed("agent_timeout", node.retryable());
        }
        if (events == null) {
            return AgentGraphNodeResult.failed("agent_failed", node.retryable());
        }
        Long agentRunId = null;
        StringBuilder text = new StringBuilder();
        String status = null;
        String errorCode = null;
        boolean retryable = false;
        for (AgentRunEvent event : events) {
            switch (event.name()) {
                case "meta" -> {
                    Object id = event.data().get("runId");
                    if (id instanceof Number number) {
                        agentRunId = number.longValue();
                    }
                }
                case "token" -> {
                    Object delta = event.data().get("delta");
                    if (delta != null) {
                        text.append(delta);
                    }
                }
                case "done" -> status = String.valueOf(event.data().get("status"));
                case "error" -> {
                    errorCode = String.valueOf(event.data().get("code"));
                    retryable = Boolean.TRUE.equals(event.data().get("retryable"));
                }
                default -> {
                    // 其他事件不影响节点结果
                }
            }
        }
        if (errorCode != null) {
            return AgentGraphNodeResult.failed(errorCode, node.retryable() && retryable
                    && !isFatalAgentError(errorCode));
        }
        if ("PENDING_APPROVAL".equals(status)) {
            return AgentGraphNodeResult.failed("agent_write_blocked", false);
        }
        if (!"COMPLETED".equals(status)) {
            return AgentGraphNodeResult.failed("agent_failed", false);
        }
        return AgentGraphNodeResult.completed(truncate(text.toString()), agentRunId);
    }

    private boolean isFatalAgentError(String errorCode) {
        return "quota_exceeded".equals(errorCode)
                || "step_limit".equals(errorCode)
                || "permission_denied".equals(errorCode)
                || "agent_write_blocked".equals(errorCode);
    }

    private String conversationId(AgentGraphRun run, AgentGraphNode node) {
        return "graph-" + run.id() + "-" + node.name();
    }

    private String message(AgentGraphRun run) {
        StringBuilder message = new StringBuilder();
        if (run.inputText() != null && !run.inputText().isBlank()) {
            message.append(run.inputText());
        }
        if (!run.outputs().isEmpty()) {
            message.append("\n\n前序节点输出：\n");
            run.outputs().forEach((name, output) -> message.append(name).append(": ").append(output).append('\n'));
        }
        if (message.isEmpty()) {
            message.append("请执行当前图节点。");
        }
        return message.toString();
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxOutputChars ? text : text.substring(0, maxOutputChars) + "…(已截断)";
    }
}
