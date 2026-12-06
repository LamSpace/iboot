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

package com.iboot.ai.interfaces.dto;

import com.iboot.ai.domain.agent.AgentTriggerRecord;

import java.time.LocalDateTime;

/**
 * 声明式触发的查询视图。
 *
 * @param id         触发 ID
 * @param source     业务来源
 * @param event      事件名
 * @param sourceRef  业务引用
 * @param agentId    目标智能体 ID
 * @param runId      运行 ID
 * @param status     状态
 * @param resultText 结果文本
 * @param errorCode  失败原因码
 * @param createTime 创建时间
 * @param finishedAt 结束时间
 * <p>主体类型用于区分用户触发与服务主体任务分析；结果文本按触发 ID 返回，供审批或任务页面展示。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentTriggerView(Long id,
                               String source,
                               String event,
                               String sourceRef,
                               Long agentId,
                               String principalType,
                               String principalId,
                               Long runId,
                               String status,
                               String resultText,
                               String errorCode,
                               LocalDateTime createTime,
                               LocalDateTime finishedAt) {

    /**
     * 由触发记录构造视图。
     *
     * @param record 触发记录
     * @return 查询视图
     */
    public static AgentTriggerView from(AgentTriggerRecord record) {
        return new AgentTriggerView(record.id(), record.source(), record.event(), record.sourceRef(),
                record.agentId(), record.principalType(), record.principalId(), record.runId(),
                record.status() == null ? null : record.status().name(),
                record.resultText(), record.errorCode(), record.createTime(), record.finishedAt());
    }
}
