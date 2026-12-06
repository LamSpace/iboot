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

import com.iboot.workflow.application.service.ApprovalItem;
import com.iboot.workflow.domain.workflow.model.LeaveApplication;

import java.time.LocalDateTime;

/**
 * 智能体审批列表项视图。
 *
 * <p>只暴露工具回答所需的字段，避免把公开审批页的完整响应契约带入工具端点。
 *
 * @param id            申请 ID
 * @param applicantName 申请人显示名
 * @param approverName  审批人显示名
 * @param leaveType     请假类型
 * @param startTime     开始时间
 * @param endTime       结束时间
 * @param reason        请假事由
 * @param status        申请状态
 * @param taskId        当前任务 ID，可为 {@code null}
 * @param createTime    提交时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record AgentApprovalItemView(Long id,
                                    String applicantName,
                                    String approverName,
                                    String leaveType,
                                    LocalDateTime startTime,
                                    LocalDateTime endTime,
                                    String reason,
                                    String status,
                                    String taskId,
                                    LocalDateTime createTime) {

    /**
     * 由应用层聚合构造视图。
     *
     * @param item 审批列表项
     * @return 列表项视图
     */
    public static AgentApprovalItemView from(final ApprovalItem item) {
        return from(item.getApplication(), item.getApplicantName(), item.getApproverName(),
                item.getTask() == null ? null : item.getTask().getTaskId());
    }

    /**
     * 由申请与显示名构造视图。
     *
     * @param application   请假申请
     * @param applicantName 申请人显示名
     * @param approverName  审批人显示名
     * @param taskId        当前任务 ID，可为 {@code null}
     * @return 列表项视图
     */
    public static AgentApprovalItemView from(final LeaveApplication application, final String applicantName,
                                             final String approverName, final String taskId) {
        return new AgentApprovalItemView(application.getId(), applicantName, approverName,
                application.getLeaveType(), application.getStartTime(), application.getEndTime(),
                application.getReason(),
                application.getStatus() == null ? null : application.getStatus().name(),
                taskId, application.getCreateTime());
    }
}
