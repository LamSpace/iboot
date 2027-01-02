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

import com.iboot.ai.application.service.wiki.WikiReviewService;
import com.iboot.ai.domain.wiki.WikiCompileJobStatus;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.security.PermissionScope;
import com.iboot.ai.infrastructure.security.PermissionScopeClient;
import com.iboot.ai.interfaces.dto.WikiCompileJobResponse;
import com.iboot.ai.interfaces.dto.WikiPageDetailResponse;
import com.iboot.ai.interfaces.dto.WikiPageSummaryResponse;
import com.iboot.ai.interfaces.dto.WikiPublishRequest;
import com.iboot.ai.interfaces.dto.WikiRollbackRequest;
import com.iboot.kernel.logging.BusinessTypeEnum;
import com.iboot.kernel.logging.Log;
import com.iboot.kernel.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Wiki 审阅与管理接口。
 *
 * <p>读取接口要求 {@code ai:wiki:query}，发布/回滚/重编译要求 {@code ai:wiki:manage}；
 * 所有请求先取得当前用户权限范围，再按页面来源文档权限交集校验可见性。操作日志不记录页面正文。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@RestController
@RequestMapping("/api/ai/wiki")
@ConditionalOnProperty(prefix = "iboot.ai.wiki", name = "enabled", havingValue = "true")
public class WikiController {

    private final WikiReviewService service;

    private final PermissionScopeClient permissionScopeClient;

    /**
     * 创建控制器。
     *
     * @param service               审阅服务
     * @param permissionScopeClient 权限范围客户端
     */
    public WikiController(WikiReviewService service, PermissionScopeClient permissionScopeClient) {
        this.service = service;
        this.permissionScopeClient = permissionScopeClient;
    }

    /**
     * 查询 Wiki 页面列表。
     *
     * @param kbId   知识库 ID；为空时查询全部可见知识库
     * @param status 状态筛选
     * @return 页面摘要列表
     */
    @GetMapping("/pages")
    @PreAuthorize("hasAuthority('ai:wiki:query')")
    public List<WikiPageSummaryResponse> pages(@RequestParam(required = false) Long kbId,
                                               @RequestParam(required = false) WikiPageStatus status) {
        return service.listPages(scope(), kbId, status);
    }

    /**
     * 查询 Wiki 页面详情。
     *
     * @param id 页面 ID
     * @return 页面详情
     */
    @GetMapping("/pages/{id}")
    @PreAuthorize("hasAuthority('ai:wiki:query')")
    public WikiPageDetailResponse page(@PathVariable long id) {
        return service.getPage(scope(), id);
    }

    /**
     * 发布页面版本。
     *
     * @param id      页面 ID
     * @param request 发布请求
     * @return 更新后的页面摘要
     */
    @PostMapping("/pages/{id}/publish")
    @PreAuthorize("hasAuthority('ai:wiki:manage')")
    @Log(title = "Wiki 审阅", businessType = BusinessTypeEnum.UPDATE,
            isSaveRequestData = false, isSaveResponseData = false)
    public WikiPageSummaryResponse publish(@PathVariable long id,
                                           @RequestBody(required = false) WikiPublishRequest request) {
        Integer revisionNo = request == null ? null : request.revisionNo();
        return service.publish(scope(), id, revisionNo, SecurityUtils.getCurrentUserId());
    }

    /**
     * 回滚页面到指定历史版本。
     *
     * @param id      页面 ID
     * @param request 回滚请求
     * @return 更新后的页面摘要
     */
    @PostMapping("/pages/{id}/rollback")
    @PreAuthorize("hasAuthority('ai:wiki:manage')")
    @Log(title = "Wiki 回滚", businessType = BusinessTypeEnum.UPDATE,
            isSaveRequestData = false, isSaveResponseData = false)
    public WikiPageSummaryResponse rollback(@PathVariable long id,
                                            @Valid @RequestBody WikiRollbackRequest request) {
        return service.rollback(scope(), id, request.revisionNo(), SecurityUtils.getCurrentUserId());
    }

    /**
     * 查询 Wiki 编译任务。
     *
     * @param kbId   知识库 ID；为空时查询全部可见知识库
     * @param status 状态筛选
     * @return 编译任务列表
     */
    @GetMapping("/compile-jobs")
    @PreAuthorize("hasAuthority('ai:wiki:query')")
    public List<WikiCompileJobResponse> compileJobs(@RequestParam(required = false) Long kbId,
                                                    @RequestParam(required = false) WikiCompileJobStatus status) {
        return service.listCompileJobs(scope(), kbId, status);
    }

    /**
     * 按文档手动触发重编译。
     *
     * @param docId 文档 ID
     * @return 编译任务
     */
    @PostMapping("/documents/{docId}/recompile")
    @PreAuthorize("hasAuthority('ai:wiki:manage')")
    @Log(title = "Wiki 重编译", businessType = BusinessTypeEnum.UPDATE,
            isSaveRequestData = false, isSaveResponseData = false)
    public WikiCompileJobResponse recompile(@PathVariable long docId) {
        return service.recompileDocument(scope(), docId, SecurityUtils.getCurrentUserId());
    }

    private PermissionScope scope() {
        return permissionScopeClient.fetchCurrentUserScope();
    }
}
