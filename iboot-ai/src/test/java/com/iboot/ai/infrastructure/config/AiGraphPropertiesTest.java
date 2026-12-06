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

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 图编排配置绑定测试。
 *
 * <p>确认 {@code iboot.ai.agent.graph.*} 绑定到 {@link AiProperties.Agent.Graph}，
 * 且不会误用知识图谱的 {@code iboot.ai.graph.*} 前缀。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AiGraphPropertiesTest {

    @Test
    void bindsGraphPropertiesUnderAgent() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("iboot.ai.agent.graph.enabled", "true")
                .withProperty("iboot.ai.agent.graph.max-attempts", "5")
                .withProperty("iboot.ai.agent.graph.approval-ttl-seconds", "120")
                .withProperty("iboot.ai.agent.graph.max-nodes", "8")
                .withProperty("iboot.ai.agent.graph.max-output-chars", "1024")
                .withProperty("iboot.ai.agent.graph.execution-timeout-seconds", "90");

        AiProperties properties = Binder.get(environment)
                .bind("iboot.ai", Bindable.of(AiProperties.class))
                .orElseThrow(() -> new IllegalStateException("配置绑定失败"));

        AiProperties.Agent.Graph graph = properties.getAgent().getGraph();
        assertThat(graph.isEnabled()).isTrue();
        assertThat(graph.getMaxAttempts()).isEqualTo(5);
        assertThat(graph.getApprovalTtlSeconds()).isEqualTo(120L);
        assertThat(graph.getMaxNodes()).isEqualTo(8);
        assertThat(graph.getMaxOutputChars()).isEqualTo(1024);
        assertThat(graph.getExecutionTimeoutSeconds()).isEqualTo(90L);
    }
}
