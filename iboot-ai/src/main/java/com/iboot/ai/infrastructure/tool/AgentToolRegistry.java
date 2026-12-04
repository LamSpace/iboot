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

package com.iboot.ai.infrastructure.tool;

import com.iboot.ai.domain.agent.AgentTool;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 智能体工具白名单注册表。
 *
 * <p>静态工具来自容器中显式声明的 {@link AgentTool} Bean；MCP 等外部工具通过
 * {@link #replaceDynamic(String, Collection)} 按服务整体替换。读路径无锁，动态集合以不可变映射
 * 发布；与静态工具或其他服务重名时整个替换失败，保留原集合。智能体的工具白名单在此进一步
 * 收窄可用集合。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class AgentToolRegistry {

    private final Map<String, AgentTool> staticTools;

    private final Map<String, Map<String, AgentTool>> dynamicTools = new ConcurrentHashMap<>();

    /**
     * 创建注册表。
     *
     * @param toolBeans 容器中的工具 Bean
     * @throws IllegalStateException 工具名重复时抛出
     */
    public AgentToolRegistry(List<AgentTool> toolBeans) {
        Map<String, AgentTool> collected = new LinkedHashMap<>();
        for (AgentTool tool : toolBeans) {
            AgentTool previous = collected.put(tool.name(), tool);
            if (previous != null) {
                throw new IllegalStateException("工具名重复：" + tool.name());
            }
        }
        this.staticTools = Map.copyOf(collected);
    }

    /**
     * 按名称查找工具。
     *
     * @param name 工具名
     * @return 工具，未登记时为空
     */
    public Optional<AgentTool> find(String name) {
        AgentTool staticTool = staticTools.get(name);
        if (staticTool != null) {
            return Optional.of(staticTool);
        }
        for (Map<String, AgentTool> tools : dynamicTools.values()) {
            AgentTool dynamicTool = tools.get(name);
            if (dynamicTool != null) {
                return Optional.of(dynamicTool);
            }
        }
        return Optional.empty();
    }

    /**
     * 按白名单筛选可用工具；未登记的名称被忽略。
     *
     * @param allowlist 智能体配置的工具白名单；为空表示无可用工具
     * @return 可用工具
     */
    public List<AgentTool> allowed(Collection<String> allowlist) {
        if (allowlist == null || allowlist.isEmpty()) {
            return List.of();
        }
        return allowlist.stream()
                .distinct()
                .map(this::find)
                .flatMap(Optional::stream)
                .toList();
    }

    /**
     * 返回全部已登记的工具名。
     *
     * @return 工具名集合
     */
    public Set<String> names() {
        Set<String> names = new LinkedHashSet<>(staticTools.keySet());
        dynamicTools.values().forEach(tools -> names.addAll(tools.keySet()));
        return Set.copyOf(names);
    }

    /**
     * 整体替换某个服务的动态工具。
     *
     * <p>先完整校验新集合，再原子发布；任一名称为空、重复，或与静态工具/其他服务冲突时抛出异常，
     * 原集合保持不变。
     *
     * @param serverName 服务名
     * @param tools      该服务的工具
     * @throws IllegalArgumentException 工具名冲突或非法时抛出
     */
    public void replaceDynamic(String serverName, Collection<AgentTool> tools) {
        if (serverName == null || serverName.isBlank()) {
            throw new IllegalArgumentException("动态工具服务名不能为空");
        }
        Map<String, AgentTool> next = new LinkedHashMap<>();
        for (AgentTool tool : tools == null ? List.<AgentTool>of() : tools) {
            if (tool == null || tool.name() == null || tool.name().isBlank()) {
                throw new IllegalArgumentException("动态工具名不能为空");
            }
            if (staticTools.containsKey(tool.name())) {
                throw new IllegalArgumentException("动态工具与静态工具重名：" + tool.name());
            }
            if (next.put(tool.name(), tool) != null) {
                throw new IllegalArgumentException("同一服务的动态工具重名：" + tool.name());
            }
            for (Map.Entry<String, Map<String, AgentTool>> entry : dynamicTools.entrySet()) {
                if (!entry.getKey().equals(serverName) && entry.getValue().containsKey(tool.name())) {
                    throw new IllegalArgumentException("动态工具与其他服务重名：" + tool.name());
                }
            }
        }
        dynamicTools.put(serverName, Map.copyOf(next));
    }

    /**
     * 注销某个服务的动态工具。
     *
     * @param serverName 服务名
     */
    public void removeDynamic(String serverName) {
        if (serverName != null) {
            dynamicTools.remove(serverName);
        }
    }

    /**
     * 返回静态工具数量，供测试与诊断使用。
     *
     * @return 静态工具数量
     */
    public int staticToolCount() {
        return staticTools.size();
    }

    /**
     * 返回动态工具总数，供测试与诊断使用。
     *
     * @return 动态工具数量
     */
    public int dynamicToolCount() {
        return dynamicTools.values().stream().mapToInt(Map::size).sum();
    }

    /**
     * 判断工具名是否已登记。
     *
     * @param name 工具名
     * @return 已登记返回 {@code true}
     */
    public boolean contains(String name) {
        return find(name).isPresent();
    }

    /**
     * 返回指定服务的动态工具数量。
     *
     * @param serverName 服务名
     * @return 工具数量
     */
    public int dynamicToolCount(String serverName) {
        return Objects.requireNonNullElse(dynamicTools.get(serverName), Map.of()).size();
    }
}
