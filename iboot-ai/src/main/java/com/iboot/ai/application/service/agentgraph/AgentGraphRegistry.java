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

import com.iboot.ai.domain.agentgraph.AgentGraphDefinition;
import com.iboot.ai.domain.agentgraph.AgentGraphNode;
import com.iboot.ai.domain.agentgraph.AgentGraphNodeType;
import com.iboot.ai.infrastructure.config.AiProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 图定义注册表。
 *
 * <p>启动时收集代码注册的 {@link AgentGraphDefinition}，校验名称唯一、入口存在、边指向已登记节点、
 * 每节点至多一条出边、无环、所有节点可达且节点数不超过配置上限。非法定义使启动失败，
 * 运行期只读，不修改图定义。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "graph.enabled"}, havingValue = "true")
public class AgentGraphRegistry {

    private final Map<String, AgentGraphDefinition> definitions;

    private final int maxNodes;

    /**
     * 创建注册表并校验全部定义。
     *
     * @param definitions 图定义 Bean
     * @param properties  AI 配置
     * @throws IllegalStateException 定义非法或名称重复
     */
    public AgentGraphRegistry(List<AgentGraphDefinition> definitions, AiProperties properties) {
        this.maxNodes = Math.max(1, properties.getAgent().getGraph().getMaxNodes());
        Map<String, AgentGraphDefinition> validated = new LinkedHashMap<>();
        for (AgentGraphDefinition definition : definitions) {
            validate(definition);
            if (validated.putIfAbsent(definition.name(), definition) != null) {
                throw new IllegalStateException("图名称重复：" + definition.name());
            }
        }
        this.definitions = Collections.unmodifiableMap(validated);
    }

    /**
     * 返回全部已注册图。
     *
     * @return 图定义列表
     */
    public List<AgentGraphDefinition> list() {
        return List.copyOf(definitions.values());
    }

    /**
     * 按名称查找图。
     *
     * @param name 图名称
     * @return 图定义；不存在时为空
     */
    public Optional<AgentGraphDefinition> find(String name) {
        return Optional.ofNullable(definitions.get(name));
    }

    /**
     * 按名称获取图，不存在时抛出异常。
     *
     * @param name 图名称
     * @return 图定义
     * @throws AgentGraphNotFoundException 图未注册
     */
    public AgentGraphDefinition require(String name) {
        return find(name).orElseThrow(() -> new AgentGraphNotFoundException("图不存在：" + name));
    }

    private void validate(AgentGraphDefinition definition) {
        if (isBlank(definition.name())) {
            throw invalid(definition, "图名称不能为空");
        }
        if (isBlank(definition.entry())) {
            throw invalid(definition, "入口节点不能为空");
        }
        if (definition.nodes().isEmpty()) {
            throw invalid(definition, "图至少需要一个节点");
        }
        if (definition.nodes().size() > maxNodes) {
            throw invalid(definition, "节点数超过上限 " + maxNodes);
        }
        Map<String, AgentGraphNode> nodes = definition.nodeMap();
        if (nodes.size() != definition.nodes().size()) {
            throw invalid(definition, "节点名称重复");
        }
        for (AgentGraphNode node : definition.nodes()) {
            validateNode(definition, node);
        }
        if (!nodes.containsKey(definition.entry())) {
            throw invalid(definition, "入口节点未登记：" + definition.entry());
        }
        for (Map.Entry<String, List<String>> edge : definition.edges().entrySet()) {
            if (!nodes.containsKey(edge.getKey())) {
                throw invalid(definition, "出边源节点未登记：" + edge.getKey());
            }
            if (edge.getValue().size() > 1) {
                throw invalid(definition, "节点只能有一条出边：" + edge.getKey());
            }
            for (String target : edge.getValue()) {
                if (!nodes.containsKey(target)) {
                    throw invalid(definition, "出边指向未登记节点：" + target);
                }
            }
        }
        Set<String> visited = new LinkedHashSet<>();
        String current = definition.entry();
        while (current != null) {
            if (!visited.add(current)) {
                throw invalid(definition, "图存在环：" + current);
            }
            List<String> outgoing = definition.outgoing(current);
            current = outgoing.isEmpty() ? null : outgoing.getFirst();
        }
        if (visited.size() != nodes.size()) {
            throw invalid(definition, "存在从入口不可达的节点");
        }
    }

    private void validateNode(AgentGraphDefinition definition, AgentGraphNode node) {
        if (isBlank(node.name())) {
            throw invalid(definition, "节点名称不能为空");
        }
        if (node.type() == null) {
            throw invalid(definition, "节点类型不能为空：" + node.name());
        }
        if (node.type() == AgentGraphNodeType.TOOL) {
            if (isBlank(node.toolName()) || node.agentId() != null) {
                throw invalid(definition, "工具节点必须且只能声明工具名：" + node.name());
            }
        } else if (node.agentId() == null || node.toolName() != null) {
            throw invalid(definition, "Agent 节点必须且只能声明 Agent ID：" + node.name());
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private IllegalStateException invalid(AgentGraphDefinition definition, String message) {
        return new IllegalStateException("图定义非法[" + definition.name() + "]：" + message);
    }
}
