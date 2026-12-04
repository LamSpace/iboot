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

package com.iboot.ai.domain.agent;

import com.iboot.ai.domain.skill.SkillSnapshot;

import java.util.List;

/**
 * 智能体定义快照。
 *
 * <p>运行开始时读取并固定，运行期间管理端的配置变更不会影响进行中的运行。
 * 技能快照同样在运行开始时固定，默认空列表表示本次运行不使用技能。
 *
 * @param id            智能体 ID
 * @param name          名称
 * @param description   描述
 * @param systemPrompt  系统提示词
 * @param model         模型标识；为 {@code null} 时使用服务默认模型
 * @param toolAllowlist 工具白名单
 * @param skills        本次运行固定的技能快照
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentDefinition(Long id,
                              String name,
                              String description,
                              String systemPrompt,
                              String model,
                              List<String> toolAllowlist,
                              List<SkillSnapshot> skills) {

    /**
     * 规范化技能快照列表，避免运行期出现 {@code null}。
     */
    public AgentDefinition {
        skills = skills == null ? List.of() : List.copyOf(skills);
    }

    /**
     * 创建不带技能的智能体定义，兼容既有调用方。
     *
     * @param id            智能体 ID
     * @param name          名称
     * @param description   描述
     * @param systemPrompt  系统提示词
     * @param model         模型标识
     * @param toolAllowlist 工具白名单
     */
    public AgentDefinition(Long id, String name, String description, String systemPrompt, String model,
                           List<String> toolAllowlist) {
        this(id, name, description, systemPrompt, model, toolAllowlist, List.of());
    }

    /**
     * 固定本次运行使用的技能快照。
     *
     * @param snapshot 技能快照
     * @return 带技能快照的新定义
     */
    public AgentDefinition withSkills(List<SkillSnapshot> snapshot) {
        return new AgentDefinition(id, name, description, systemPrompt, model, toolAllowlist, snapshot);
    }
}
