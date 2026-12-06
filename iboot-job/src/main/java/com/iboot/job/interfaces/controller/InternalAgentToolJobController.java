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

package com.iboot.job.interfaces.controller;

import com.iboot.job.application.service.JobApplicationService;
import com.iboot.job.application.service.JobQueryApplicationService;
import com.iboot.job.application.service.backup.BackupApplicationService;
import com.iboot.job.domain.backup.model.BackupRecord;
import com.iboot.job.interfaces.dto.response.BackupRecordResponse;
import com.iboot.job.interfaces.dto.response.BackupSummaryResponse;
import com.iboot.job.interfaces.dto.response.JobLogResponse;
import com.iboot.job.interfaces.dto.response.JobResponse;
import com.iboot.kernel.logging.BusinessTypeEnum;
import com.iboot.kernel.logging.Log;
import com.iboot.kernel.security.SecurityUtils;
import com.iboot.kernel.web.PageResult;
import com.iboot.kernel.web.Result;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 智能体任务与备份工具内部接口。
 *
 * <p>仅供 {@code iboot-ai} 调用，路径不在 {@code /api/**} 下，不进入网关外部路由。
 * 端点保留 JWT 认证与提供方权限校验；调用方证书身份由服务间授权限制为 {@code iboot-ai}。
 * 写端点仍受 {@code @PreAuthorize} 约束，不能因 AI 侧的确认状态而绕过。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Hidden
@RestController
@RequestMapping("/internal/agent-tools/job")
public class InternalAgentToolJobController {

    private final JobApplicationService jobApplicationService;

    private final JobQueryApplicationService jobQueryApplicationService;

    private final BackupApplicationService backupApplicationService;

    /**
     * 创建内部工具控制器。
     *
     * @param jobApplicationService     定时任务应用服务
     * @param jobQueryApplicationService 任务查询服务
     * @param backupApplicationService  备份应用服务
     */
    public InternalAgentToolJobController(final JobApplicationService jobApplicationService,
                                          final JobQueryApplicationService jobQueryApplicationService,
                                          final BackupApplicationService backupApplicationService) {
        this.jobApplicationService = jobApplicationService;
        this.jobQueryApplicationService = jobQueryApplicationService;
        this.backupApplicationService = backupApplicationService;
    }

    /**
     * 查询备份概览。
     *
     * @return 备份功能开关、总数、总占用与最近成功时间
     */
    @GetMapping("/backups/summary")
    @PreAuthorize("hasAuthority('backup:record:list')")
    public Result<BackupSummaryResponse> backupSummary() {
        return Result.success(BackupSummaryResponse.from(backupApplicationService.summary()));
    }

    /**
     * 手动触发一次备份。
     *
     * @return 运行中的备份记录
     */
    @PostMapping("/backups")
    @PreAuthorize("hasAuthority('backup:record:create')")
    @Log(title = "智能体工具-触发备份", businessType = BusinessTypeEnum.OTHER)
    public Result<BackupRecordResponse> triggerBackup() {
        BackupRecord record = backupApplicationService.triggerManual(SecurityUtils.getCurrentUsername());
        return Result.success(BackupRecordResponse.from(record));
    }

    /**
     * 分页查询定时任务。
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页数量
     * @param jobName  任务名称关键字，可为 {@code null}
     * @param jobGroup 任务组，可为 {@code null}
     * @param status   状态：0-暂停，1-正常；可为 {@code null}
     * @return 定时任务分页结果
     */
    @GetMapping("/list")
    @PreAuthorize("hasAuthority('job:list')")
    public Result<PageResult<JobResponse>> list(@RequestParam(defaultValue = "1") Integer pageNum,
                                                @RequestParam(defaultValue = "10") Integer pageSize,
                                                @RequestParam(required = false) String jobName,
                                                @RequestParam(required = false) String jobGroup,
                                                @RequestParam(required = false) Integer status) {
        return Result.success(jobQueryApplicationService.page(pageNum, pageSize, jobName, jobGroup, status));
    }

    /**
     * 分页查询指定任务的执行日志。
     *
     * @param id       任务 ID
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页数量
     * @return 任务日志分页结果
     */
    @GetMapping("/{id}/logs")
    @PreAuthorize("hasAuthority('job:log')")
    public Result<PageResult<JobLogResponse>> logs(@PathVariable Long id,
                                                   @RequestParam(defaultValue = "1") Integer pageNum,
                                                   @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(jobQueryApplicationService.logPage(pageNum, pageSize, id, null, null, null,
                null, null));
    }

    /**
     * 立即执行一次任务。
     *
     * @param id 任务 ID
     * @return 无数据的成功响应
     */
    @PostMapping("/{id}/run")
    @PreAuthorize("hasAuthority('job:run')")
    @Log(title = "智能体工具-立即执行任务", businessType = BusinessTypeEnum.OTHER)
    public Result<Void> run(@PathVariable Long id) {
        jobApplicationService.runJob(id);
        return Result.success();
    }
}
