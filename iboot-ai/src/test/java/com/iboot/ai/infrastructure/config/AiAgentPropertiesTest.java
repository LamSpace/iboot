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
 * 智能体下游地址配置绑定测试。
 *
 * <p>确认审批服务的基地址绑定到 {@code iboot.ai.agent.workflow-base-url}，
 * 并保留注册中心服务名作为默认值，避免把内部地址写死。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AiAgentPropertiesTest {

    @Test
    void bindsWorkflowBaseUrl() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("iboot.ai.agent.workflow-base-url", "https://workflow.internal");

        AiProperties properties = Binder.get(environment)
                .bind("iboot.ai", Bindable.of(AiProperties.class))
                .orElseThrow(() -> new IllegalStateException("配置绑定失败"));

        assertThat(properties.getAgent().getWorkflowBaseUrl()).isEqualTo("https://workflow.internal");
    }

    @Test
    void defaultsWorkflowBaseUrlToServiceName() {
        AiProperties properties = new AiProperties();

        assertThat(properties.getAgent().getWorkflowBaseUrl()).isEqualTo("http://iboot-workflow");
    }
}
