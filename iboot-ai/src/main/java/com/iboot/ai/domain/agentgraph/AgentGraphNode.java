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

import java.util.Map;

/**
 * 图节点定义。
 *
 * <p>工具节点使用 {@code toolName} 与固定参数；Agent 节点使用 {@code agentId}。
 * 出边由 {@link AgentGraphDefinition#edges()} 统一声明，v1 每个节点至多一条出边。
 *
 * @param name      节点名
 * @param type      节点类型
 * @param toolName  工具名；Agent 节点为 {@code null}
 * @param agentId   Agent ID；工具节点为 {@code null}
 * @param arguments 工具固定参数；Agent 节点为空
 * @param retryable 失败是否可重试
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentGraphNode(String name, AgentGraphNodeType type, String toolName, Long agentId,
                             Map<String, Object> arguments, boolean retryable) {

    /**
     * 规范化参数表，避免空值。
     */
    public AgentGraphNode {
        arguments = arguments == null ? Map.of() : Map.copyOf(arguments);
    }

    /**
     * 创建工具节点。
     *
     * @param name      节点名
     * @param toolName  工具名
     * @param arguments 固定参数
     * @param retryable 是否可重试
     * @return 工具节点
     */
    public static AgentGraphNode tool(String name, String toolName, Map<String, Object> arguments,
                                      boolean retryable) {
        return new AgentGraphNode(name, AgentGraphNodeType.TOOL, toolName, null, arguments, retryable);
    }

    /**
     * 创建 Agent 节点。
     *
     * @param name      节点名
     * @param agentId   Agent ID
     * @param retryable 是否可重试
     * @return Agent 节点
     */
    public static AgentGraphNode agent(String name, long agentId, boolean retryable) {
        return new AgentGraphNode(name, AgentGraphNodeType.AGENT, null, agentId, Map.of(), retryable);
    }
}
