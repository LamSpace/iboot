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

package com.iboot.ai.application.service.agent;

import com.iboot.ai.domain.agent.AgentTriggerRecord;
import com.iboot.ai.domain.agent.AgentTriggerStatus;

/**
 * 一次声明式触发的结果。
 *
 * @param triggerId 触发 ID；无操作时为空
 * @param runId     智能体运行 ID；尚未启动时为空
 * @param status    触发状态；无操作时为空
 * @param noop      是否没有可执行的触发定义
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentTriggerResult(Long triggerId,
                                 Long runId,
                                 AgentTriggerStatus status,
                                 boolean noop) {

    /**
     * 无操作结果。
     *
     * @return 无操作结果
     */
    public static AgentTriggerResult none() {
        return new AgentTriggerResult(null, null, null, true);
    }

    /**
     * 由触发记录构造结果。
     *
     * @param record 触发记录
     * @return 触发结果
     */
    public static AgentTriggerResult of(AgentTriggerRecord record) {
        return new AgentTriggerResult(record.id(), record.runId(), record.status(), false);
    }
}
