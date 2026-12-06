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
import com.iboot.ai.domain.agent.ApprovalGrant;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.domain.agentgraph.AgentGraphDefinition;
import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeState;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeStatus;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeType;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.domain.agentgraph.AgentGraphRunStatus;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.AgentGraphRunRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import com.iboot.ai.infrastructure.tool.ToolArguments;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 图执行器。
 *
 * <p>按单活动节点顺序执行：节点完成后写检查点；写工具节点停在待确认；
 * 确认后按记录的原始工具与参数、携带一次性 {@link ApprovalGrant} 执行并继续；
 * 失败节点按 {@code retryable} 与上限重试，已完成节点不重复执行。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "graph.enabled"}, havingValue = "true")
public class AgentGraphExecutor {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final TypeReference<Map<String, Object>> ARGS_TYPE = new TypeReference<>() {
    };

    private final AgentGraphRunRepository repository;

    private final AgentToolRegistry tools;

    private final AiMetrics metrics;

    private final Map<AgentGraphNodeType, AgentGraphNodeHandler> handlers;

    private final int maxOutputChars;

    private final long approvalTtlSeconds;

    /**
     * 创建图执行器。
     *
     * @param repository 图运行仓储
     * @param tools      工具注册表
     * @param metrics    指标
     * @param handlers   节点处理器
     * @param properties AI 配置
     */
    public AgentGraphExecutor(AgentGraphRunRepository repository, AgentToolRegistry tools, AiMetrics metrics,
                              List<AgentGraphNodeHandler> handlers, AiProperties properties) {
        this.repository = repository;
        this.tools = tools;
        this.metrics = metrics;
        Map<AgentGraphNodeType, AgentGraphNodeHandler> mapped = new EnumMap<>(AgentGraphNodeType.class);
        for (AgentGraphNodeHandler handler : handlers) {
            if (mapped.putIfAbsent(handler.type(), handler) != null) {
                throw new IllegalStateException("重复的图节点处理器：" + handler.type());
            }
        }
        this.handlers = Map.copyOf(mapped);
        this.maxOutputChars = Math.max(1, properties.getAgent().getGraph().getMaxOutputChars());
        this.approvalTtlSeconds = Math.max(1, properties.getAgent().getGraph().getApprovalTtlSeconds());
    }

    /**
     * 从未完成的当前节点继续执行。
     *
     * @param context    调用者上下文
     * @param definition 图定义
     * @param run        图运行
     * @return 执行后的运行
     */
    public AgentGraphRun start(AgentContext context, AgentGraphDefinition definition, AgentGraphRun run) {
        return run(context, definition, run);
    }

    /**
     * 确认后执行待确认写工具并继续。
     *
     * @param context    调用者上下文
     * @param definition 图定义
     * @param run        已认领的图运行
     * @return 执行后的运行
     */
    public AgentGraphRun approve(AgentContext context, AgentGraphDefinition definition, AgentGraphRun run) {
        String nodeName = run.currentNode();
        AgentGraphNode node = definition.node(nodeName).orElse(null);
        if (node == null) {
            return fail(run, nodeName, 0, "node_missing");
        }
        String toolName = run.pendingTool();
        if (toolName == null || !toolName.equals(node.toolName())) {
            return fail(run, nodeName, run.node(nodeName).attempts(), "pending_tool_mismatch");
        }
        AgentTool tool = tools.find(toolName).orElse(null);
        if (tool == null) {
            return fail(run, nodeName, run.node(nodeName).attempts(), "tool_unavailable");
        }
        Map<String, Object> arguments;
        try {
            arguments = MAPPER.readValue(run.pendingArgsJson(), ARGS_TYPE);
        } catch (RuntimeException e) {
            return fail(run, nodeName, run.node(nodeName).attempts(), "invalid_pending_args");
        }
        AgentContext execContext = new AgentContext(context.userId(), context.bearerToken(),
                context.permissions(), run.id(),
                new ApprovalGrant(toolName, run.pendingArgsDigest()), action -> { });
        int attempts = run.node(nodeName).attempts();
        while (attempts < run.maxAttempts()) {
            attempts++;
            long startedAt = System.nanoTime();
            ToolOutcome outcome = tool.execute(execContext, arguments);
            metrics.agentGraphNode(node.type().name(), outcome.status().name(),
                    Duration.ofNanos(System.nanoTime() - startedAt));
            if (outcome.status() == ToolOutcome.Status.OK) {
                String output = truncate(outcome.content());
                AgentGraphRun completed = run
                        .withNode(nodeName, run.node(nodeName).completed(attempts,
                                GraphDigests.sha256(output), null))
                        .withOutput(nodeName, output)
                        .withCurrentNode(definition.next(nodeName))
                        .withStatus(AgentGraphRunStatus.RUNNING)
                        .clearPending();
                repository.saveRunning(completed);
                metrics.agentGraphApproval("approved");
                return run(context, definition, completed);
            }
            if (outcome.status() == ToolOutcome.Status.DENIED) {
                return fail(run, nodeName, attempts, "permission_denied");
            }
            if (outcome.status() == ToolOutcome.Status.PENDING) {
                return fail(run, nodeName, attempts, "approval_bypass");
            }
            if (!node.retryable()) {
                return fail(run, nodeName, attempts, "write_failed");
            }
        }
        return fail(run, nodeName, attempts, "write_failed");
    }

    /**
     * 拒绝待确认动作。
     *
     * @param definition 图定义
     * @param run        图运行
     * @return 拒绝后的运行
     */
    public AgentGraphRun reject(AgentGraphDefinition definition, AgentGraphRun run) {
        String nodeName = run.currentNode();
        AgentGraphRun rejected = run
                .withNode(nodeName, run.node(nodeName).withStatus(AgentGraphNodeStatus.SKIPPED))
                .withStatus(AgentGraphRunStatus.REJECTED)
                .clearPending();
        repository.markFinished(rejected, AgentGraphRunStatus.REJECTED, null);
        metrics.agentGraphApproval("rejected");
        metrics.agentGraphRun("rejected");
        return rejected;
    }

    /**
     * 把过期的待确认运行置为过期。
     *
     * @param run 图运行
     * @return 过期后的运行
     */
    public AgentGraphRun expire(AgentGraphRun run) {
        String nodeName = run.currentNode();
        AgentGraphRun expired = run
                .withNode(nodeName, run.node(nodeName).withStatus(AgentGraphNodeStatus.SKIPPED))
                .withStatus(AgentGraphRunStatus.EXPIRED)
                .clearPending();
        repository.markFinished(expired, AgentGraphRunStatus.EXPIRED, "approval_expired");
        metrics.agentGraphApproval("expired");
        metrics.agentGraphRun("expired");
        return expired;
    }

    private AgentGraphRun run(AgentContext context, AgentGraphDefinition definition, AgentGraphRun run) {
        String nodeName = run.currentNode();
        while (nodeName != null) {
            AgentGraphNode node = definition.node(nodeName).orElse(null);
            if (node == null) {
                return fail(run, nodeName, 0, "node_missing");
            }
            AgentGraphNodeState state = run.node(nodeName);
            if (state.status() == AgentGraphNodeStatus.COMPLETED
                    || state.status() == AgentGraphNodeStatus.SKIPPED) {
                nodeName = definition.next(nodeName);
                run = run.withCurrentNode(nodeName);
                continue;
            }
            AgentGraphNodeHandler handler = handlers.get(node.type());
            if (handler == null) {
                return fail(run, nodeName, state.attempts(), "handler_missing");
            }
            int attempts = state.attempts();
            while (true) {
                if (attempts >= run.maxAttempts()) {
                    return fail(run, nodeName, attempts, "attempts_exhausted");
                }
                attempts++;
                long startedAt = System.nanoTime();
                AgentGraphNodeResult result;
                try {
                    result = handler.execute(context, run, node);
                } catch (RuntimeException e) {
                    metrics.agentGraphNode(node.type().name(), "FAILED",
                            Duration.ofNanos(System.nanoTime() - startedAt));
                    return fail(run, nodeName, attempts, "node_error");
                }
                metrics.agentGraphNode(node.type().name(), result.status().name(),
                        Duration.ofNanos(System.nanoTime() - startedAt));
                if (result.status() == AgentGraphNodeStatus.COMPLETED) {
                    String output = truncate(result.output());
                    run = run
                            .withNode(nodeName, state.completed(attempts, GraphDigests.sha256(output),
                                    result.agentRunId()))
                            .withOutput(nodeName, output)
                            .withCurrentNode(definition.next(nodeName))
                            .withStatus(AgentGraphRunStatus.RUNNING);
                    repository.saveRunning(run);
                    break;
                }
                if (result.status() == AgentGraphNodeStatus.PENDING_APPROVAL) {
                    String argsJson = ToolArguments.canonicalJson(result.pendingArgs());
                    String digest = ToolArguments.digest(result.pendingArgs());
                    LocalDateTime expires = LocalDateTime.now().plusSeconds(approvalTtlSeconds);
                    run = run
                            .withNode(nodeName, state.withAttempts(Math.max(0, attempts - 1))
                                    .withStatus(AgentGraphNodeStatus.PENDING_APPROVAL))
                            .withPending(result.pendingTool(), argsJson, digest, expires)
                            .withStatus(AgentGraphRunStatus.PENDING_APPROVAL);
                    repository.markPending(run);
                    metrics.agentGraphRun("pending");
                    return run;
                }
                if (!result.retryable() || attempts >= run.maxAttempts()) {
                    return fail(run, nodeName, attempts, result.errorCode());
                }
                metrics.agentGraphRetry(nodeName);
            }
            nodeName = run.currentNode();
        }
        run = run.withStatus(AgentGraphRunStatus.COMPLETED).withCurrentNode(null);
        repository.markCompleted(run);
        metrics.agentGraphRun("completed");
        return run;
    }

    private AgentGraphRun fail(AgentGraphRun run, String nodeName, int attempts, String errorCode) {
        AgentGraphRun failed = run
                .withNode(nodeName, run.node(nodeName).failed(attempts, errorCode))
                .withStatus(AgentGraphRunStatus.FAILED)
                .withCurrentNode(nodeName)
                .clearPending();
        repository.markFinished(failed, AgentGraphRunStatus.FAILED, errorCode);
        metrics.agentGraphRun("failed");
        metrics.agentGraphFailure(errorCode);
        return failed;
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxOutputChars ? text : text.substring(0, maxOutputChars) + "…(已截断)";
    }
}
