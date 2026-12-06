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

package com.iboot.workflow.interfaces.controller;

import com.iboot.workflow.application.service.ApprovalApplicationService;
import com.iboot.workflow.application.service.ApprovalDetail;
import com.iboot.workflow.application.service.ApprovalItem;
import com.iboot.workflow.application.service.LeaveQuotaTransferApplicationService;
import com.iboot.workflow.application.service.quota.LeaveQuotaSnapshot;
import com.iboot.workflow.infrastructure.agent.AgentTriggerClient;
import com.iboot.kernel.agent.AgentTriggerEvent;
import com.iboot.kernel.logging.Log;
import com.iboot.kernel.logging.BusinessTypeEnum;
import com.iboot.kernel.web.BusinessException;
import com.iboot.kernel.web.PageResult;
import com.iboot.kernel.web.Result;
import com.iboot.workflow.domain.workflow.model.LeaveApplication;
import com.iboot.workflow.domain.workflow.model.LeaveStatus;
import com.iboot.workflow.domain.workflow.model.WorkflowHistoryItem;
import com.iboot.kernel.security.SecurityUtils;
import com.iboot.workflow.interfaces.dto.request.ApprovalDecisionRequest;
import com.iboot.workflow.interfaces.dto.request.LeaveApplyRequest;
import com.iboot.workflow.interfaces.dto.request.LeaveQuotaTransferRequest;
import com.iboot.workflow.interfaces.dto.response.ApprovalDetailResponse;
import com.iboot.workflow.interfaces.dto.response.ApprovalHistoryResponse;
import com.iboot.workflow.interfaces.dto.response.ApprovalItemResponse;
import com.iboot.workflow.interfaces.dto.response.LeaveApplicationResponse;
import com.iboot.workflow.interfaces.dto.response.LeaveQuotaTransferResponse;
import com.iboot.workflow.interfaces.dto.response.LeaveQuotaViewResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.*;

import java.time.Year;
import java.util.Map;

/**
 * 审批中心控制器。
 *
 * <p>提供请假发起、待办/已办/我的申请查询、详情与通过/驳回接口。发起与自助查询使用
 * {@code approval:apply}，审批操作使用 {@code approval:approve}，管理员通过
 * {@code approval:list} 或 {@code approval:query} 查看全部数据；额度划转使用
 * {@code approval:quota:transfer}。
 *
 * @author iBoot Team
 * @since 1.0.0
 * @see ApprovalApplicationService
 */
@Tag(name = "审批中心", description = "请假审批相关接口")
@RestController
@RequestMapping("/api/approval")
public class ApprovalController {

    private static final String PERMISSION_VIEW_ALL = "approval:list";

    private static final String PERMISSION_QUERY_ALL = "approval:query";

    private final ApprovalApplicationService approvalApplicationService;

    private final LeaveQuotaTransferApplicationService leaveQuotaTransferApplicationService;

    private final AgentTriggerClient agentTriggerClient;

    @SuppressWarnings("all")
    public ApprovalController(final ApprovalApplicationService approvalApplicationService,
                              final LeaveQuotaTransferApplicationService leaveQuotaTransferApplicationService,
                              final AgentTriggerClient agentTriggerClient) {
        this.approvalApplicationService = approvalApplicationService;
        this.leaveQuotaTransferApplicationService = leaveQuotaTransferApplicationService;
        this.agentTriggerClient = agentTriggerClient;
    }

    /**
     * 发起请假申请。
     *
     * @param request 请假请求
     * @return 创建后的申请
     */
    @Operation(summary = "发起请假")
    @PostMapping(version = "1", value = "/leave")
    @PreAuthorize("hasAuthority('approval:apply')")
    @Log(title = "审批中心", businessType = BusinessTypeEnum.INSERT)
    public Result<LeaveApplicationResponse> apply(@Valid @RequestBody LeaveApplyRequest request) {
        LeaveApplication application = approvalApplicationService.submit(
                SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentUsername(), request.getApproverId(),
                request.getLeaveType(), request.getStartTime(), request.getEndTime(), request.getReason());
        LeaveApplicationResponse response = new LeaveApplicationResponse();
        fillApplication(response, application, null, null);
        trigger(AgentTriggerEvent.APPROVAL_SUBMITTED, application.getId());
        return Result.success(response);
    }

    /**
     * 查询当前用户的待办。
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页数量
     * @return 待办分页结果
     */
    @Operation(summary = "查询我的待办")
    @GetMapping(version = "1", value = "/todo")
    @PreAuthorize("hasAuthority('approval:approve')")
    public Result<PageResult<ApprovalItemResponse>> todo(@RequestParam(defaultValue = "1") Integer pageNum,
                                                         @RequestParam(defaultValue = "10") Integer pageSize) {
        PageResult<ApprovalItem> page = approvalApplicationService.findTodo(
                SecurityUtils.getCurrentUserId(), pageNum, pageSize);
        return Result.success(toItemPage(page));
    }

    /**
     * 查询当前用户的已办。
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页数量
     * @return 已办分页结果
     */
    @Operation(summary = "查询我的已办")
    @GetMapping(version = "1", value = "/done")
    @PreAuthorize("hasAuthority('approval:approve')")
    public Result<PageResult<ApprovalItemResponse>> done(@RequestParam(defaultValue = "1") Integer pageNum,
                                                         @RequestParam(defaultValue = "10") Integer pageSize) {
        PageResult<ApprovalItem> page = approvalApplicationService.findDone(
                SecurityUtils.getCurrentUserId(), pageNum, pageSize);
        return Result.success(toItemPage(page));
    }

    /**
     * 查询当前用户提交的申请。
     *
     * @param status   状态筛选，可为 {@code null}
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页数量
     * @return 申请分页结果
     */
    @Operation(summary = "查询我的申请")
    @GetMapping(version = "1", value = "/mine")
    @PreAuthorize("hasAuthority('approval:apply')")
    public Result<PageResult<ApprovalItemResponse>> mine(@RequestParam(required = false) String status,
                                                         @RequestParam(defaultValue = "1") Integer pageNum,
                                                         @RequestParam(defaultValue = "10") Integer pageSize) {
        PageResult<ApprovalItem> page = approvalApplicationService.findMine(
                SecurityUtils.getCurrentUserId(), parseStatus(status), pageNum, pageSize);
        return Result.success(toItemPage(page));
    }

    /**
     * 查询本人年度请假额度。
     *
     * @param year 年度，为空时取当前年度
     * @return 额度视图
     */
    @Operation(summary = "查询本人请假额度")
    @GetMapping(version = "1", value = "/leave/quota")
    @PreAuthorize("isAuthenticated()")
    public Result<LeaveQuotaViewResponse> quota(@RequestParam(required = false) Integer year) {
        int targetYear = year == null ? Year.now().getValue() : year;
        LeaveQuotaSnapshot snapshot = approvalApplicationService.quota(
                SecurityUtils.getCurrentUserId(), targetYear);
        return Result.success(LeaveQuotaViewResponse.from(snapshot));
    }

    /**
     * 把指定年度的额度从划出方转给划入方。
     *
     * <p>使用 Seata TCC：本接口只发起 Try，Confirm/Cancel 由协调器回调额度服务。
     * 接口成功返回时额度已冻结，最终状态以额度服务的划转记录为准。
     *
     * @param request 划转请求
     * @return 划转标识与初始状态
     */
    @Operation(summary = "额度划转")
    @PostMapping(version = "1", value = "/leave/quota/transfer")
    @PreAuthorize("hasAuthority('approval:quota:transfer')")
    public Result<LeaveQuotaTransferResponse> transfer(@Valid @RequestBody LeaveQuotaTransferRequest request) {
        String transferId = leaveQuotaTransferApplicationService.transfer(
                request.getFromUserId(), request.getToUserId(), request.getYear(), request.getCount());
        return Result.success(new LeaveQuotaTransferResponse(transferId, "TRYING"));
    }

    /**
     * 查询申请详情与审批历史。
     *
     * @param id 申请 ID
     * @return 详情
     */
    @Operation(summary = "查询申请详情")
    @GetMapping(version = "1", value = "/{id}")
    @PreAuthorize("isAuthenticated()")
    public Result<ApprovalDetailResponse> detail(@PathVariable Long id) {
        ApprovalDetail detail = approvalApplicationService.detail(id, SecurityUtils.getCurrentUserId(),
                canViewAll());
        ApprovalDetailResponse response = new ApprovalDetailResponse();
        LeaveApplicationResponse applicationResponse = new LeaveApplicationResponse();
        fillApplication(applicationResponse, detail.getApplication(), detail.getApplicantName(),
                detail.getApproverName());
        response.setApplication(applicationResponse);
        response.setHistory(detail.getHistory().stream()
                .map(item -> toHistoryResponse(item, detail))
                .toList());
        return Result.success(response);
    }

    /**
     * 审批通过。
     *
     * @param id      申请 ID
     * @param request 审批意见
     * @return 空结果
     */
    @Operation(summary = "审批通过")
    @PostMapping(version = "1", value = "/{id}/approve")
    @PreAuthorize("hasAuthority('approval:approve')")
    @Log(title = "审批中心", businessType = BusinessTypeEnum.UPDATE)
    public Result<Void> approve(@PathVariable Long id,
                                @Valid @RequestBody ApprovalDecisionRequest request) {
        approvalApplicationService.approve(id, SecurityUtils.getCurrentUserId(),
                SecurityUtils.getCurrentUsername(), request.getComment());
        trigger(AgentTriggerEvent.APPROVAL_APPROVED, id);
        return Result.success();
    }

    /**
     * 审批驳回。
     *
     * @param id      申请 ID
     * @param request 驳回原因
     * @return 空结果
     */
    @Operation(summary = "审批驳回")
    @PostMapping(version = "1", value = "/{id}/reject")
    @PreAuthorize("hasAuthority('approval:approve')")
    @Log(title = "审批中心", businessType = BusinessTypeEnum.UPDATE)
    public Result<Void> reject(@PathVariable Long id,
                               @Valid @RequestBody ApprovalDecisionRequest request) {
        approvalApplicationService.reject(id, SecurityUtils.getCurrentUserId(),
                SecurityUtils.getCurrentUsername(), request.getComment());
        trigger(AgentTriggerEvent.APPROVAL_REJECTED, id);
        return Result.success();
    }

    /**
     * 在业务成功后异步上报触发事件；失败由客户端吞掉，不影响审批结果。
     *
     * @param event 事件
     * @param id    申请 ID
     */
    private void trigger(AgentTriggerEvent event, Long id) {
        agentTriggerClient.trigger(event, String.valueOf(id),
                "approval:" + event.name().toLowerCase() + ":" + id,
                Map.of("applicationId", String.valueOf(id)));
    }

    private PageResult<ApprovalItemResponse> toItemPage(final PageResult<ApprovalItem> page) {
        return new PageResult<>(page.getData().stream().map(this::toItemResponse).toList(),
                page.getTotal(), page.getPageNum(), page.getPageSize());
    }

    private ApprovalItemResponse toItemResponse(final ApprovalItem item) {
        ApprovalItemResponse response = new ApprovalItemResponse();
        fillApplication(response, item.getApplication(), item.getApplicantName(), item.getApproverName());
        if (item.getTask() != null) {
            response.setTaskId(item.getTask().getTaskId());
            response.setTaskName(item.getTask().getTaskName());
            response.setTaskCreateTime(item.getTask().getCreateTime());
        }
        if (item.getHistory() != null) {
            response.setCompletedTime(item.getHistory().getTime());
        }
        return response;
    }

    private ApprovalHistoryResponse toHistoryResponse(final WorkflowHistoryItem item,
                                                      final ApprovalDetail detail) {
        ApprovalHistoryResponse response = new ApprovalHistoryResponse();
        response.setActivityName(item.getActivityName());
        response.setActorId(item.getActorId());
        response.setApproved(item.getApproved());
        response.setComment(item.getComment());
        response.setTime(item.getTime());
        response.setActorName("提交申请".equals(item.getActivityName())
                ? detail.getApplicantName() : detail.getApproverName());
        return response;
    }

    private void fillApplication(final LeaveApplicationResponse response, final LeaveApplication application,
                                 final String applicantName, final String approverName) {
        response.setId(application.getId());
        response.setApplicantId(application.getApplicantId());
        response.setApplicantName(applicantName);
        response.setApproverId(application.getApproverId());
        response.setApproverName(approverName);
        response.setLeaveType(application.getLeaveType());
        response.setStartTime(application.getStartTime());
        response.setEndTime(application.getEndTime());
        response.setReason(application.getReason());
        response.setStatus(application.getStatus() == null ? null : application.getStatus().name());
        response.setApproveComment(application.getApproveComment());
        response.setCreateTime(application.getCreateTime());
    }

    private LeaveStatus parseStatus(final String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return LeaveStatus.valueOf(status.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(400, "非法的申请状态");
        }
    }

    private boolean canViewAll() {
        Authentication authentication = SecurityUtils.getAuthentication();
        if (authentication == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(authority -> PERMISSION_VIEW_ALL.equals(authority)
                        || PERMISSION_QUERY_ALL.equals(authority));
    }
}
