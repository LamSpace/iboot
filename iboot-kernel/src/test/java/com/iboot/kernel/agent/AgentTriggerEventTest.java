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

package com.iboot.kernel.agent;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 触发事件的来源契约测试。
 *
 * <p>事件名是跨服务契约；任务失败事件必须稳定解析为 {@code job} 来源，未知事件失败关闭。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentTriggerEventTest {

    /**
     * 任务失败事件来源为 job。
     */
    @Test
    void jobFailedBelongsToJobSource() {
        AgentTriggerEvent event = AgentTriggerEvent.parse("JOB_FAILED");

        assertThat(event).isEqualTo(AgentTriggerEvent.JOB_FAILED);
        assertThat(event.source()).isEqualTo("job");
    }

    /**
     * 未知事件按非法参数处理。
     */
    @Test
    void unknownEventIsRejected() {
        assertThatThrownBy(() -> AgentTriggerEvent.parse("NOT_AN_EVENT"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
