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

package com.iboot.ai.interfaces.controller;

import com.iboot.ai.application.service.skill.SkillApplicationService;
import com.iboot.ai.interfaces.dto.ReviewerAvailabilityResponse;
import com.iboot.ai.interfaces.dto.SkillRequest;
import com.iboot.ai.interfaces.dto.SkillResponse;
import com.iboot.ai.interfaces.dto.SkillReviewRequest;
import com.iboot.kernel.logging.BusinessTypeEnum;
import com.iboot.kernel.logging.Log;
import com.iboot.kernel.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 技能库接口。
 *
 * <p>查询、创建、审核、发布与管理分别由五个权限码控制。治理接口记录操作日志，但不把技能正文
 * 写入请求或响应日志，避免内容进入审计表。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@RestController
@RequestMapping("/api/ai/skills")
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = "enabled", havingValue = "true")
public class SkillController {

    private final SkillApplicationService service;

    /**
     * 创建控制器。
     *
     * @param service 技能应用服务
     */
    public SkillController(SkillApplicationService service) {
        this.service = service;
    }

    /**
     * 查询运行可用技能。
     *
     * @return 内置技能、已发布全局技能与本人私有技能
     */
    @GetMapping("/available")
    @PreAuthorize("hasAuthority('ai:skill:use')")
    public List<SkillResponse> available() {
        return service.available(SecurityUtils.getCurrentUserId()).stream().map(SkillResponse::from).toList();
    }

    /**
     * 查询本人技能。
     *
     * @return 本人技能
     */
    @GetMapping("/mine")
    @PreAuthorize("hasAuthority('ai:skill:create')")
    public List<SkillResponse> mine() {
        return service.mine(SecurityUtils.getCurrentUserId()).stream().map(SkillResponse::from).toList();
    }

    /**
     * 查询待审核队列。
     *
     * @return 待审核技能
     */
    @GetMapping("/pending")
    @PreAuthorize("hasAuthority('ai:skill:review')")
    public List<SkillResponse> pending() {
        return service.pending().stream().map(SkillResponse::from).toList();
    }

    /**
     * 查询全部用户技能。
     *
     * @return 全部用户技能
     */
    @GetMapping("/all")
    @PreAuthorize("hasAuthority('ai:skill:manage')")
    public List<SkillResponse> all() {
        return service.all().stream().map(SkillResponse::from).toList();
    }

    /**
     * 查询审核人可用性。
     *
     * @return 布尔值与原因
     */
    @GetMapping("/reviewer-availability")
    @PreAuthorize("hasAuthority('ai:skill:create')")
    public ReviewerAvailabilityResponse reviewerAvailability() {
        boolean available = service.hasOtherReviewer(SecurityUtils.getCurrentUserId());
        return new ReviewerAvailabilityResponse(available, available ? null : "需要至少一名其他审核人");
    }

    /**
     * 查询单个技能。
     *
     * @param id 技能 ID
     * @return 技能
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('ai:skill:use')")
    public SkillResponse get(@PathVariable long id) {
        return SkillResponse.from(service.get(id, SecurityUtils.getCurrentUserId(), canManage()));
    }

    /**
     * 创建技能。
     *
     * @param request 创建请求
     * @return 创建后的技能
     */
    @PostMapping
    @PreAuthorize("hasAuthority('ai:skill:create')")
    @Log(title = "技能库", businessType = BusinessTypeEnum.INSERT,
            isSaveRequestData = false, isSaveResponseData = false)
    public SkillResponse create(@Valid @RequestBody SkillRequest request) {
        return SkillResponse.from(service.create(request, SecurityUtils.getCurrentUserId()));
    }

    /**
     * 编辑技能。
     *
     * @param id      技能 ID
     * @param request 编辑请求
     * @return 编辑后的技能
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('ai:skill:create')")
    @Log(title = "技能库", businessType = BusinessTypeEnum.UPDATE,
            isSaveRequestData = false, isSaveResponseData = false)
    public SkillResponse update(@PathVariable long id, @Valid @RequestBody SkillRequest request) {
        return SkillResponse.from(service.update(id, request, SecurityUtils.getCurrentUserId()));
    }

    /**
     * 删除技能。
     *
     * @param id 技能 ID
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('ai:skill:create') or hasAuthority('ai:skill:manage')")
    @Log(title = "技能库", businessType = BusinessTypeEnum.DELETE, isSaveResponseData = false)
    public void delete(@PathVariable long id) {
        service.delete(id, SecurityUtils.getCurrentUserId(), canManage());
    }

    /**
     * 提交全局技能审核。
     *
     * @param id 技能 ID
     * @return 提交后的技能
     */
    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('ai:skill:create')")
    @Log(title = "技能库", businessType = BusinessTypeEnum.UPDATE, isSaveResponseData = false)
    public SkillResponse submit(@PathVariable long id) {
        return SkillResponse.from(service.submit(id, SecurityUtils.getCurrentUserId()));
    }

    /**
     * 审核技能。
     *
     * @param id      技能 ID
     * @param request 审核请求
     * @return 审核后的技能
     */
    @PostMapping("/{id}/review")
    @PreAuthorize("hasAuthority('ai:skill:review')")
    @Log(title = "技能审核", businessType = BusinessTypeEnum.UPDATE, isSaveResponseData = false)
    public SkillResponse review(@PathVariable long id, @RequestBody SkillReviewRequest request) {
        return SkillResponse.from(service.review(id, SecurityUtils.getCurrentUserId(),
                request.approve(), request.comment()));
    }

    /**
     * 发布已审核技能。
     *
     * @param id 技能 ID
     * @return 发布后的技能
     */
    @PostMapping("/{id}/publish")
    @PreAuthorize("hasAuthority('ai:skill:publish')")
    @Log(title = "技能发布", businessType = BusinessTypeEnum.UPDATE, isSaveResponseData = false)
    public SkillResponse publish(@PathVariable long id) {
        return SkillResponse.from(service.publish(id, SecurityUtils.getCurrentUserId()));
    }

    /**
     * 下架技能。
     *
     * @param id 技能 ID
     * @return 下架后的技能
     */
    @PostMapping("/{id}/suspend")
    @PreAuthorize("hasAuthority('ai:skill:manage')")
    @Log(title = "技能下架", businessType = BusinessTypeEnum.UPDATE, isSaveResponseData = false)
    public SkillResponse suspend(@PathVariable long id) {
        return SkillResponse.from(service.suspend(id, SecurityUtils.getCurrentUserId()));
    }

    /**
     * 恢复已下架技能。
     *
     * @param id 技能 ID
     * @return 恢复后的技能
     */
    @PostMapping("/{id}/restore")
    @PreAuthorize("hasAuthority('ai:skill:manage')")
    @Log(title = "技能恢复", businessType = BusinessTypeEnum.UPDATE, isSaveResponseData = false)
    public SkillResponse restore(@PathVariable long id) {
        return SkillResponse.from(service.restore(id, SecurityUtils.getCurrentUserId()));
    }

    private boolean canManage() {
        return SecurityUtils.getCurrentPermissions().contains("ai:skill:manage");
    }
}
