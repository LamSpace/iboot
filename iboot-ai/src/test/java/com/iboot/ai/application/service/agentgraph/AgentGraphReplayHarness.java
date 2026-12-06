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
import com.iboot.ai.domain.agentgraph.AgentGraphDefinition;
import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeState;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeType;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.domain.agentgraph.AgentGraphRunStatus;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.metrics.AiMetrics;
import com.iboot.ai.infrastructure.persistence.AgentGraphRunRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.Mockito.mock;

/**
 * 图回放测试工具。
 *
 * <p>用脚本化节点输出驱动真实图执行器，写节点停在待确认；批准时由记录型工具返回录制输出，
 * 拒绝时不执行写工具。回放不调用真实模型或下游服务。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
final class AgentGraphReplayHarness {

    private static final long USER_ID = 7L;

    private static final long RUN_ID = 1L;

    private final AgentGraphDefinition definition;

    private final Map<String, String> outputs;

    private final Set<String> writeNodes;

    private final List<String> sequence = new ArrayList<>();

    private final AtomicInteger writeCalls = new AtomicInteger();

    /**
     * 创建回放工具。
     *
     * @param definition 图定义
     * @param outputs    节点脚本化输出
     * @param writeNodes 写节点名
     */
    AgentGraphReplayHarness(AgentGraphDefinition definition, Map<String, String> outputs,
                            Set<String> writeNodes) {
        this.definition = definition;
        this.outputs = Map.copyOf(outputs);
        this.writeNodes = Set.copyOf(writeNodes);
    }

    /**
     * 回放一次图运行。
     *
     * @param approve 是否批准写节点；{@code false} 表示拒绝
     * @return 回放结果
     */
    ReplayResult replay(boolean approve) {
        AgentGraphNodeHandler toolHandler = new AgentGraphNodeHandler() {
            @Override
            public AgentGraphNodeType type() {
                return AgentGraphNodeType.TOOL;
            }

            @Override
            public AgentGraphNodeResult execute(AgentContext context, AgentGraphRun run, AgentGraphNode node) {
                sequence.add(node.name());
                if (writeNodes.contains(node.name())) {
                    return AgentGraphNodeResult.pending(node.toolName(), node.arguments());
                }
                return AgentGraphNodeResult.completed(outputs.getOrDefault(node.name(), ""), null);
            }
        };
        AgentGraphNodeHandler agentHandler = new AgentGraphNodeHandler() {
            @Override
            public AgentGraphNodeType type() {
                return AgentGraphNodeType.AGENT;
            }

            @Override
            public AgentGraphNodeResult execute(AgentContext context, AgentGraphRun run, AgentGraphNode node) {
                sequence.add(node.name());
                return AgentGraphNodeResult.completed(outputs.getOrDefault(node.name(), ""), null);
            }
        };
        List<AgentTool> tools = definition.nodes().stream()
                .filter(node -> writeNodes.contains(node.name()))
                .map(this::recordedTool)
                .map(tool -> (AgentTool) tool)
                .toList();
        AgentToolRegistry registry = new AgentToolRegistry(tools);
        AgentGraphExecutor executor = new AgentGraphExecutor(mock(AgentGraphRunRepository.class), registry,
                mock(AiMetrics.class), List.of(toolHandler, agentHandler), properties());
        AgentGraphRun run = initialRun();
        AgentGraphRun afterStart = executor.start(context(), definition, run);
        boolean paused = afterStart.status() == AgentGraphRunStatus.PENDING_APPROVAL;
        AgentGraphRun result = afterStart;
        if (paused) {
            result = approve
                    ? executor.approve(context(), definition, afterStart.withStatus(AgentGraphRunStatus.EXECUTING))
                    : executor.reject(definition, afterStart);
        }
        return new ReplayResult(result, List.copyOf(sequence), writeCalls.get(), paused);
    }

    private RecordedWriteTool recordedTool(AgentGraphNode node) {
        return new RecordedWriteTool(node.toolName(), outputs.getOrDefault(node.name(), ""));
    }

    private AgentContext context() {
        return new AgentContext(USER_ID, "tk-1", Set.of("ai:agent:use", "backup:record:create"),
                null, null, action -> { });
    }

    private AgentGraphRun initialRun() {
        Map<String, AgentGraphNodeState> nodes = new LinkedHashMap<>();
        for (AgentGraphNode node : definition.nodes()) {
            nodes.put(node.name(), AgentGraphNodeState.initial(node.type()));
        }
        return new AgentGraphRun(RUN_ID, definition.name(), USER_ID, "", AgentGraphRunStatus.RUNNING,
                definition.entry(), nodes, Map.of(), null, null, null, null, 3, null, null, null, null);
    }

    private AiProperties properties() {
        AiProperties properties = new AiProperties();
        properties.getAgent().getGraph().setMaxAttempts(3);
        properties.getAgent().getGraph().setApprovalTtlSeconds(300);
        properties.getAgent().getGraph().setMaxOutputChars(1_000);
        return properties;
    }

    /**
     * 回放结果。
     *
     * @param run       最终运行
     * @param sequence  节点执行序列
     * @param writeCalls 写工具调用次数
     * @param paused    是否在写节点暂停
     */
    record ReplayResult(AgentGraphRun run, List<String> sequence, int writeCalls, boolean paused) {
    }

    /**
     * 记录型写工具：只在有授权时返回录制输出。
     */
    private final class RecordedWriteTool implements AgentTool {

        private final String name;

        private final String output;

        private RecordedWriteTool(String name, String output) {
            this.name = name;
            this.output = output;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String description() {
            return name;
        }

        @Override
        public Map<String, Object> parameterSchema() {
            return Map.of("type", "object");
        }

        @Override
        public boolean readOnly() {
            return false;
        }

        @Override
        public String requiredPermission() {
            return "backup:record:create";
        }

        @Override
        public ToolOutcome execute(AgentContext context, Map<String, Object> arguments) {
            if (context.grant() == null) {
                return ToolOutcome.pending("需要确认");
            }
            writeCalls.incrementAndGet();
            return ToolOutcome.ok(output);
        }
    }
}
