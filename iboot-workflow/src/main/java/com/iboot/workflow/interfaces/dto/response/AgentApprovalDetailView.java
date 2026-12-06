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

import com.iboot.workflow.application.service.ApprovalDetail;

import java.util.List;

/**
 * 智能体审批详情视图。
 *
 * @param application 申请信息
 * @param history     审批历史，按时间升序
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentApprovalDetailView(AgentApprovalItemView application,
                                      List<AgentApprovalHistoryView> history) {

    /**
     * 由应用层聚合构造视图。
     *
     * @param detail 审批详情聚合
     * @return 详情视图
     */
    public static AgentApprovalDetailView from(final ApprovalDetail detail) {
        AgentApprovalItemView application = AgentApprovalItemView.from(detail.getApplication(),
                detail.getApplicantName(), detail.getApproverName(), null);
        return new AgentApprovalDetailView(application,
                detail.getHistory().stream().map(AgentApprovalHistoryView::from).toList());
    }
}
