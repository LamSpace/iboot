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

package com.iboot.job.infrastructure.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 调度服务触发配置默认值测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentTriggerPropertiesTest {

    @Test
    void failureAnalysisIsDisabledByDefault() {
        AgentTriggerProperties properties = new AgentTriggerProperties();

        assertThat(properties.getFailure().isEnabled()).isFalse();
        assertThat(properties.getFailure().getCooldownSeconds()).isEqualTo(600L);
        assertThat(properties.getFailure().getDailyLimit()).isEqualTo(20);
    }
}
