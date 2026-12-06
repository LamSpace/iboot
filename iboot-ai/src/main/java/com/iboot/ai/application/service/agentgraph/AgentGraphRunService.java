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

import com.iboot.ai.application.service.agent.AgentRunConflictException;
import com.iboot.ai.application.service.agent.AgentRunExpiredException;
import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agentgraph.AgentGraphDefinition;
import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeState;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeStatus;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.domain.agentgraph.AgentGraphRunStatus;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.AgentGraphRunRepository;
import com.iboot.ai.interfaces.dto.AgentGraphNodeView;
import com.iboot.ai.interfaces.dto.AgentGraphPendingView;
import com.iboot.ai.interfaces.dto.AgentGraphRunView;
import com.iboot.ai.interfaces.dto.AgentGraphSummary;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 图运行应用服务。
 *
 * <p>负责创建运行、异步提交执行、查询与确认/拒绝；执行细节由 {@link AgentGraphExecutor} 完成。
 * 运行按用户隔离，状态迁移通过仓储的条件 UPDATE 完成；过期与超时在查询/确认时判定。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "graph.enabled"}, havingValue = "true")
public class AgentGraphRunService {

    private final AgentGraphRegistry registry;

    private final AgentGraphRunRepository repository;

    private final AgentGraphExecutor executor;

    private final AiMetrics metrics;

    private final TaskExecutor taskExecutor;

    private final int maxAttempts;

    private final long executionTimeoutSeconds;

    /**
     * 创建图运行服务。
     *
     * @param registry                图注册表
     * @param repository              图运行仓储
     * @param executor                图执行器
     * @param metrics                 指标
     * @param taskExecutor            异步任务执行器
     * @param properties              AI 配置
     */
    public AgentGraphRunService(AgentGraphRegistry registry, AgentGraphRunRepository repository,
                                AgentGraphExecutor executor, AiMetrics metrics,
                                @Qualifier("agentGraphTaskExecutor") TaskExecutor taskExecutor,
                                AiProperties properties) {
        this.registry = registry;
        this.repository = repository;
        this.executor = executor;
        this.metrics = metrics;
        this.taskExecutor = taskExecutor;
        this.maxAttempts = Math.max(1, properties.getAgent().getGraph().getMaxAttempts());
        this.executionTimeoutSeconds = Math.max(1, properties.getAgent().getGraph().getExecutionTimeoutSeconds());
    }

    /**
     * 列出已注册图。
     *
     * @return 图摘要
     */
    public List<AgentGraphSummary> list() {
        return registry.list().stream()
                .map(definition -> new AgentGraphSummary(definition.name(), definition.description(),
                        definition.nodes().size()))
                .toList();
    }

    /**
     * 启动一次图运行。
     *
     * @param context   调用者上下文
     * @param graphName 图名称
     * @param input     图输入
     * @return 运行视图
     */
    public AgentGraphRunView start(AgentContext context, String graphName, String input) {
        AgentGraphDefinition definition = registry.require(graphName);
        Map<String, AgentGraphNodeState> nodes = new LinkedHashMap<>();
        for (AgentGraphNode node : definition.nodes()) {
            nodes.put(node.name(), AgentGraphNodeState.initial(node.type()));
        }
        AgentGraphRun run = new AgentGraphRun(null, definition.name(), context.userId(),
                input == null ? "" : input, AgentGraphRunStatus.RUNNING, definition.entry(), nodes, Map.of(),
                null, null, null, null, maxAttempts, null, null, null, null);
        long runId = repository.insert(run);
        AgentGraphRun started = repository.findById(runId)
                .orElseThrow(() -> new IllegalStateException("图运行创建失败"));
        submit(runId, () -> executeStart(context, definition, runId));
        return view(definition, repository.findById(runId).orElse(started));
    }

    /**
     * 查询图运行。
     *
     * @param context 调用者上下文
     * @param runId   运行 ID
     * @return 运行视图
     */
    public AgentGraphRunView query(AgentContext context, long runId) {
        AgentGraphRun run = loadActive(context.userId(), runId);
        AgentGraphDefinition definition = requireDefinition(run.graphName());
        return view(definition, run);
    }

    /**
     * 确认或拒绝待确认动作。
     *
     * @param context 调用者上下文
     * @param runId   运行 ID
     * @param approve 是否批准
     * @return 运行视图
     */
    public AgentGraphRunView confirm(AgentContext context, long runId, boolean approve) {
        AgentGraphRun run = findOwned(context.userId(), runId);
        AgentGraphDefinition definition = requireDefinition(run.graphName());
        if (run.status() == AgentGraphRunStatus.EXPIRED) {
            throw new AgentRunExpiredException();
        }
        if (run.status() != AgentGraphRunStatus.PENDING_APPROVAL) {
            throw new AgentRunConflictException("运行不在待确认状态");
        }
        if (run.pendingExpiresAt() != null && run.pendingExpiresAt().isBefore(LocalDateTime.now())) {
            executor.expire(run);
            throw new AgentRunExpiredException();
        }
        if (!approve) {
            return view(definition, executor.reject(definition, run));
        }
        if (repository.claimForApproval(runId, context.userId()) == 0) {
            throw new AgentRunConflictException("运行已被处理");
        }
        AgentGraphRun claimed = repository.findById(runId)
                .orElseThrow(() -> new AgentGraphNotFoundException("图运行不存在"));
        submit(runId, () -> executeApprove(context, definition, runId));
        return view(definition, repository.findById(runId).orElse(claimed));
    }

    private AgentGraphRun findOwned(long userId, long runId) {
        return repository.findByIdAndUser(runId, userId)
                .orElseThrow(() -> new AgentGraphNotFoundException("图运行不存在"));
    }

    private AgentGraphRun loadActive(long userId, long runId) {
        AgentGraphRun run = findOwned(userId, runId);
        if (run.status() == AgentGraphRunStatus.PENDING_APPROVAL
                && run.pendingExpiresAt() != null
                && run.pendingExpiresAt().isBefore(LocalDateTime.now())) {
            repository.markExpired(runId, LocalDateTime.now());
            run = repository.findById(runId).orElse(run);
        }
        if (run.status() == AgentGraphRunStatus.RUNNING
                || run.status() == AgentGraphRunStatus.EXECUTING) {
            repository.markStaleFailed(runId, executionTimeoutSeconds);
            run = repository.findById(runId).orElse(run);
        }
        return run;
    }

    private AgentGraphDefinition requireDefinition(String graphName) {
        return registry.find(graphName)
                .orElseThrow(() -> new AgentGraphNotFoundException("图不存在：" + graphName));
    }

    private void executeStart(AgentContext context, AgentGraphDefinition definition, long runId) {
        AgentGraphRun run = repository.findById(runId).orElse(null);
        if (run == null || run.status() != AgentGraphRunStatus.RUNNING) {
            return;
        }
        executor.start(context, definition, run);
    }

    private void executeApprove(AgentContext context, AgentGraphDefinition definition, long runId) {
        AgentGraphRun run = repository.findById(runId).orElse(null);
        if (run == null || run.status() != AgentGraphRunStatus.EXECUTING) {
            return;
        }
        executor.approve(context, definition, run);
    }

    private void submit(long runId, Runnable task) {
        taskExecutor.execute(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                failAsync(runId, "graph_error");
            }
        });
    }

    private void failAsync(long runId, String errorCode) {
        AgentGraphRun run = repository.findById(runId).orElse(null);
        if (run == null || terminal(run.status())) {
            return;
        }
        String nodeName = run.currentNode();
        AgentGraphRun failed = run.withStatus(AgentGraphRunStatus.FAILED);
        if (nodeName != null && run.nodes().containsKey(nodeName)) {
            failed = failed.withNode(nodeName,
                    run.node(nodeName).failed(run.node(nodeName).attempts(), errorCode));
        }
        repository.markFinished(failed, AgentGraphRunStatus.FAILED, errorCode);
        metrics.agentGraphRun("failed");
        metrics.agentGraphFailure(errorCode);
    }

    private boolean terminal(AgentGraphRunStatus status) {
        return status == AgentGraphRunStatus.COMPLETED
                || status == AgentGraphRunStatus.REJECTED
                || status == AgentGraphRunStatus.EXPIRED
                || status == AgentGraphRunStatus.FAILED;
    }

    private AgentGraphRunView view(AgentGraphDefinition definition, AgentGraphRun run) {
        List<AgentGraphNodeView> nodes = run.nodes().entrySet().stream()
                .map(entry -> {
                    AgentGraphNodeState state = entry.getValue();
                    return new AgentGraphNodeView(entry.getKey(), state.type().name(), state.status().name(),
                            state.attempts(), state.outputDigest(), state.agentRunId(), state.errorCode());
                })
                .toList();
        String output = run.outputs().get(definition.terminal());
        if (output == null && !run.outputs().isEmpty()) {
            output = run.outputs().values().stream().reduce((first, second) -> second).orElse(null);
        }
        AgentGraphPendingView pending = run.status() == AgentGraphRunStatus.PENDING_APPROVAL
                ? new AgentGraphPendingView(run.pendingTool(), run.pendingArgsDigest(), run.pendingExpiresAt())
                : null;
        return new AgentGraphRunView(run.id(), run.graphName(), run.status().name(), run.currentNode(),
                nodes, output, pending, run.errorCode(), run.createTime(), run.finishedAt());
    }
}
