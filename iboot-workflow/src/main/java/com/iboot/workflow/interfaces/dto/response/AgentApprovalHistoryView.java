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

package com.iboot.workflow.interfaces.dto.response;

import com.iboot.workflow.domain.workflow.model.WorkflowHistoryItem;

import java.time.LocalDateTime;

/**
 * 智能体审批历史视图。
 *
 * @param activityName 节点名称
 * @param approved     是否通过，可为 {@code null}
 * @param comment      审批意见
 * @param time         处理时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentApprovalHistoryView(String activityName,
                                       Boolean approved,
                                       String comment,
                                       LocalDateTime time) {

    /**
     * 由领域模型构造视图。
     *
     * @param item 审批历史项
     * @return 历史视图
     */
    public static AgentApprovalHistoryView from(final WorkflowHistoryItem item) {
        return new AgentApprovalHistoryView(item.getActivityName(), item.getApproved(), item.getComment(),
                item.getTime());
    }
}
