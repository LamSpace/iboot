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

import com.iboot.kernel.logging.BusinessTypeEnum;
import com.iboot.kernel.logging.Log;
import com.iboot.kernel.security.SecurityUtils;
import com.iboot.kernel.web.PageResult;
import com.iboot.kernel.web.Result;
import com.iboot.workflow.application.service.ApprovalApplicationService;
import com.iboot.workflow.application.service.ApprovalDetail;
import com.iboot.workflow.application.service.ApprovalItem;
import com.iboot.workflow.interfaces.dto.request.ApprovalDecisionRequest;
import com.iboot.workflow.interfaces.dto.response.AgentApprovalDetailView;
import com.iboot.workflow.interfaces.dto.response.AgentApprovalItemView;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 智能体审批工具内部接口。
 *
 * <p>仅供 {@code iboot-ai} 调用，路径不在 {@code /api/**} 下，不进入网关外部路由。
 * 端点保留 JWT 认证与 {@code approval:approve} 权限校验；调用方证书身份由服务间授权
 * 限制为 {@code iboot-ai}。写端点仍受 {@code @PreAuthorize} 与审批服务的状态机约束。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Hidden
@RestController
@RequestMapping("/internal/agent-tools/approval")
public class InternalAgentToolApprovalController {

    private static final String PERMISSION_VIEW_ALL = "approval:list";

    private final ApprovalApplicationService approvalApplicationService;

    /**
     * 创建内部工具控制器。
     *
     * @param approvalApplicationService 审批应用服务
     */
    public InternalAgentToolApprovalController(final ApprovalApplicationService approvalApplicationService) {
        this.approvalApplicationService = approvalApplicationService;
    }

    /**
     * 查询当前用户的待办。
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页数量
     * @return 待办分页结果
     */
    @GetMapping("/todo")
    @PreAuthorize("hasAuthority('approval:approve')")
    public Result<PageResult<AgentApprovalItemView>> todo(@RequestParam(defaultValue = "1") Integer pageNum,
                                                          @RequestParam(defaultValue = "10") Integer pageSize) {
        PageResult<ApprovalItem> page = approvalApplicationService.findTodo(
                SecurityUtils.getCurrentUserId(), pageNum, pageSize);
        return Result.success(new PageResult<>(page.getData().stream().map(AgentApprovalItemView::from).toList(),
                page.getTotal(), page.getPageNum(), page.getPageSize()));
    }

    /**
     * 查询申请详情与审批历史。
     *
     * @param id 申请 ID
     * @return 详情视图
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('approval:approve')")
    public Result<AgentApprovalDetailView> detail(@PathVariable Long id) {
        boolean canViewAll = SecurityUtils.getCurrentPermissions().contains(PERMISSION_VIEW_ALL);
        ApprovalDetail detail = approvalApplicationService.detail(id, SecurityUtils.getCurrentUserId(), canViewAll);
        return Result.success(AgentApprovalDetailView.from(detail));
    }

    /**
     * 审批通过。
     *
     * @param id      申请 ID
     * @param request 审批意见
     * @return 空结果
     */
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('approval:approve')")
    @Log(title = "智能体工具-审批通过", businessType = BusinessTypeEnum.UPDATE)
    public Result<Void> approve(@PathVariable Long id, @Valid @RequestBody ApprovalDecisionRequest request) {
        approvalApplicationService.approve(id, SecurityUtils.getCurrentUserId(),
                SecurityUtils.getCurrentUsername(), request.getComment());
        return Result.success();
    }

    /**
     * 审批驳回。
     *
     * @param id      申请 ID
     * @param request 驳回原因
     * @return 空结果
     */
    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('approval:approve')")
    @Log(title = "智能体工具-审批驳回", businessType = BusinessTypeEnum.UPDATE)
    public Result<Void> reject(@PathVariable Long id, @Valid @RequestBody ApprovalDecisionRequest request) {
        approvalApplicationService.reject(id, SecurityUtils.getCurrentUserId(),
                SecurityUtils.getCurrentUsername(), request.getComment());
        return Result.success();
    }
}
