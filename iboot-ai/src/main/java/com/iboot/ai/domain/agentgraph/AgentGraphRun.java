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

package com.iboot.ai.domain.agentgraph;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 图运行聚合。
 *
 * <p>对应 {@code ai_agent_graph_run} 的一行；包含状态机、节点状态、节点输出与待确认动作。
 * 运行记录按用户隔离，输出只保存裁剪后的文本与摘要。
 *
 * @param id                 运行 ID
 * @param graphName          图名称
 * @param userId             发起用户
 * @param inputText          图输入文本
 * @param status             运行状态
 * @param currentNode        当前节点；完成时为空
 * @param nodes              节点状态
 * @param outputs            节点输出
 * @param pendingTool        待确认工具名
 * @param pendingArgsJson    待确认参数 JSON
 * @param pendingArgsDigest  待确认参数摘要
 * @param pendingExpiresAt   待确认过期时间
 * @param maxAttempts        单节点最大尝试次数
 * @param errorCode          失败原因码
 * @param createTime         创建时间
 * @param updateTime         更新时间
 * @param finishedAt         结束时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentGraphRun(Long id, String graphName, Long userId, String inputText,
                            AgentGraphRunStatus status,
                            String currentNode, Map<String, AgentGraphNodeState> nodes,
                            Map<String, String> outputs, String pendingTool, String pendingArgsJson,
                            String pendingArgsDigest, LocalDateTime pendingExpiresAt, int maxAttempts,
                            String errorCode, LocalDateTime createTime, LocalDateTime updateTime,
                            LocalDateTime finishedAt) {

    /**
     * 复制可变集合，避免调用方修改运行内部状态。
     */
    public AgentGraphRun {
        nodes = nodes == null ? Map.of() : new LinkedHashMap<>(nodes);
        outputs = outputs == null ? Map.of() : new LinkedHashMap<>(outputs);
    }

    /**
     * 返回指定节点的状态。
     *
     * @param nodeName 节点名
     * @return 节点状态
     */
    public AgentGraphNodeState node(String nodeName) {
        AgentGraphNodeState state = nodes.get(nodeName);
        if (state == null) {
            throw new IllegalStateException("未知图节点：" + nodeName);
        }
        return state;
    }

    /**
     * 返回指定状态的新运行。
     *
     * @param next 新状态
     * @return 运行副本
     */
    public AgentGraphRun withStatus(AgentGraphRunStatus next) {
        return new AgentGraphRun(id, graphName, userId, inputText, next, currentNode, nodes, outputs, pendingTool,
                pendingArgsJson, pendingArgsDigest, pendingExpiresAt, maxAttempts, errorCode, createTime,
                updateTime, finishedAt);
    }

    /**
     * 返回指定当前节点的新运行。
     *
     * @param node 当前节点
     * @return 运行副本
     */
    public AgentGraphRun withCurrentNode(String node) {
        return new AgentGraphRun(id, graphName, userId, inputText, status, node, nodes, outputs, pendingTool,
                pendingArgsJson, pendingArgsDigest, pendingExpiresAt, maxAttempts, errorCode, createTime,
                updateTime, finishedAt);
    }

    /**
     * 返回替换节点状态的新运行。
     *
     * @param nodeName 节点名
     * @param state    节点状态
     * @return 运行副本
     */
    public AgentGraphRun withNode(String nodeName, AgentGraphNodeState state) {
        Map<String, AgentGraphNodeState> copy = new LinkedHashMap<>(nodes);
        copy.put(nodeName, state);
        return new AgentGraphRun(id, graphName, userId, inputText, status, currentNode, copy, outputs, pendingTool,
                pendingArgsJson, pendingArgsDigest, pendingExpiresAt, maxAttempts, errorCode, createTime,
                updateTime, finishedAt);
    }

    /**
     * 返回记录节点输出的新运行。
     *
     * @param nodeName 节点名
     * @param output   节点输出
     * @return 运行副本
     */
    public AgentGraphRun withOutput(String nodeName, String output) {
        Map<String, String> copy = new LinkedHashMap<>(outputs);
        copy.put(nodeName, output);
        return new AgentGraphRun(id, graphName, userId, inputText, status, currentNode, nodes, copy, pendingTool,
                pendingArgsJson, pendingArgsDigest, pendingExpiresAt, maxAttempts, errorCode, createTime,
                updateTime, finishedAt);
    }

    /**
     * 返回记录待确认动作的新运行。
     *
     * @param tool     工具名
     * @param argsJson 参数 JSON
     * @param digest   参数摘要
     * @param expires  过期时间
     * @return 运行副本
     */
    public AgentGraphRun withPending(String tool, String argsJson, String digest, LocalDateTime expires) {
        return new AgentGraphRun(id, graphName, userId, inputText, status, currentNode, nodes, outputs, tool, argsJson,
                digest, expires, maxAttempts, errorCode, createTime, updateTime, finishedAt);
    }

    /**
     * 返回清空待确认动作的新运行。
     *
     * @return 运行副本
     */
    public AgentGraphRun clearPending() {
        return new AgentGraphRun(id, graphName, userId, inputText, status, currentNode, nodes, outputs, null, null,
                null, null, maxAttempts, errorCode, createTime, updateTime, finishedAt);
    }

    /**
     * 返回结束状态的新运行。
     *
     * @param next        终态
     * @param code        失败原因码
     * @param finishedAt  结束时间
     * @return 运行副本
     */
    public AgentGraphRun finish(AgentGraphRunStatus next, String code, LocalDateTime finishedAt) {
        return new AgentGraphRun(id, graphName, userId, inputText, next, currentNode, nodes, outputs, null, null,
                null, null, maxAttempts, code, createTime, updateTime, finishedAt);
    }
}
