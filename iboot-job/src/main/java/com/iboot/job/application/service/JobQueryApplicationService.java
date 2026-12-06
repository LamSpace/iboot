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

package com.iboot.job.application.service;

import com.iboot.job.domain.job.model.Job;
import com.iboot.job.domain.job.model.JobLog;
import com.iboot.job.interfaces.dto.response.JobLogResponse;
import com.iboot.job.interfaces.dto.response.JobResponse;
import com.iboot.kernel.web.PageResult;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 定时任务与执行日志的只读查询服务。
 *
 * <p>把公开任务页与 Agent 内部工具端点共用的「带条件/不带条件」分页分支与响应映射收口，
 * 保证两个入口使用同一套筛选条件与总数统计。本类只读，不触发任务执行。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
public class JobQueryApplicationService {

    /**
     * 默认页码。
     */
    private static final int DEFAULT_PAGE_NUM = 1;

    /**
     * 默认每页数量。
     */
    private static final int DEFAULT_PAGE_SIZE = 10;

    private final JobApplicationService jobApplicationService;

    /**
     * 创建查询服务。
     *
     * @param jobApplicationService 定时任务应用服务
     */
    public JobQueryApplicationService(final JobApplicationService jobApplicationService) {
        this.jobApplicationService = jobApplicationService;
    }

    /**
     * 分页查询定时任务。
     *
     * @param pageNum  页码，从 1 开始；为 {@code null} 时使用默认值
     * @param pageSize 每页数量；为 {@code null} 时使用默认值
     * @param jobName  任务名称关键字，可为 {@code null}
     * @param jobGroup 任务组，可为 {@code null}
     * @param status   状态：0-暂停，1-正常；可为 {@code null}
     * @return 定时任务分页结果
     */
    public PageResult<JobResponse> page(final Integer pageNum, final Integer pageSize, final String jobName,
                                        final String jobGroup, final Integer status) {
        int num = pageNum == null ? DEFAULT_PAGE_NUM : pageNum;
        int size = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        List<Job> jobs;
        long total;
        if (jobName != null || jobGroup != null || status != null) {
            jobs = jobApplicationService.getJobPageByCondition(jobName, jobGroup, status, num, size);
            total = jobApplicationService.countJobsByCondition(jobName, jobGroup, status);
        } else {
            jobs = jobApplicationService.getJobPage(num, size);
            total = jobApplicationService.countJobs();
        }
        return new PageResult<>(jobs.stream().map(JobResponse::from).toList(), total, num, size);
    }

    /**
     * 分页查询任务执行日志。
     *
     * @param pageNum   页码，从 1 开始；为 {@code null} 时使用默认值
     * @param pageSize  每页数量；为 {@code null} 时使用默认值
     * @param jobId     任务 ID，可为 {@code null}
     * @param jobName   任务名称关键字，可为 {@code null}
     * @param jobGroup  任务组，可为 {@code null}
     * @param status    执行状态：0-失败，1-成功；可为 {@code null}
     * @param beginTime 开始时间，可为 {@code null}
     * @param endTime   结束时间，可为 {@code null}
     * @return 任务日志分页结果
     */
    public PageResult<JobLogResponse> logPage(final Integer pageNum, final Integer pageSize, final Long jobId,
                                              final String jobName, final String jobGroup, final Integer status,
                                              final LocalDateTime beginTime, final LocalDateTime endTime) {
        int num = pageNum == null ? DEFAULT_PAGE_NUM : pageNum;
        int size = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        List<JobLog> logs;
        long total;
        if (jobId != null || jobName != null || jobGroup != null || status != null || beginTime != null
                || endTime != null) {
            logs = jobApplicationService.getJobLogPageByCondition(jobId, jobName, jobGroup, status, beginTime,
                    endTime, num, size);
            total = jobApplicationService.countJobLogsByCondition(jobId, jobName, jobGroup, status, beginTime,
                    endTime);
        } else {
            logs = jobApplicationService.getJobLogPage(num, size);
            total = jobApplicationService.countJobLogs();
        }
        return new PageResult<>(logs.stream().map(JobLogResponse::from).toList(), total, num, size);
    }
}
