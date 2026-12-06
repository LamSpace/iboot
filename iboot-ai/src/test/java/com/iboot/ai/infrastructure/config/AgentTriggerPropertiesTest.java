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

package com.iboot.ai.infrastructure.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 声明式触发配置校验测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentTriggerPropertiesTest {

    /**
     * 合法定义通过校验。
     */
    @Test
    @DisplayName("合法触发定义通过校验")
    void acceptsValidDefinition() {
        AiProperties properties = properties(definition("APPROVAL_APPROVED", "workflow", 1L));

        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    /**
     * 未知事件使启动失败。
     */
    @Test
    @DisplayName("未知事件被拒绝")
    void rejectsUnknownEvent() {
        AiProperties properties = properties(definition("APPROVAL_UNKNOWN", "workflow", 1L));

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("未知触发事件");
    }

    /**
     * 来源与事件声明不一致时拒绝。
     */
    @Test
    @DisplayName("来源与事件不匹配时拒绝")
    void rejectsMismatchedSource() {
        AiProperties properties = properties(definition("APPROVAL_APPROVED", "job", 1L));

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("触发来源不匹配");
    }

    /**
     * 缺少智能体 ID 时拒绝。
     */
    @Test
    @DisplayName("缺少智能体 ID 时拒绝")
    void rejectsMissingAgent() {
        AiProperties properties = properties(definition("APPROVAL_APPROVED", "workflow", null));

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("智能体 ID 非法");
    }

    /**
     * 同一来源与事件重复定义时拒绝。
     */
    @Test
    @DisplayName("重复触发定义被拒绝")
    void rejectsDuplicateDefinition() {
        AiProperties properties = properties(
                definition("APPROVAL_APPROVED", "workflow", 1L),
                definition("APPROVAL_APPROVED", "workflow", 2L));

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("触发定义重复");
    }

    private AiProperties properties(AiProperties.Agent.TriggerDefinition... definitions) {
        AiProperties properties = new AiProperties();
        properties.getAgent().getTriggers().setDefinitions(List.of(definitions));
        return properties;
    }

    private AiProperties.Agent.TriggerDefinition definition(String event, String source, Long agentId) {
        AiProperties.Agent.TriggerDefinition definition = new AiProperties.Agent.TriggerDefinition();
        definition.setEvent(event);
        definition.setSource(source);
        definition.setAgentId(agentId);
        definition.setPromptTemplate("请分析 {{applicationId}}");
        return definition;
    }
}
