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

import com.iboot.job.interfaces.dto.response.JobLogResponse;
import com.iboot.job.interfaces.dto.response.JobResponse;
import com.iboot.kernel.web.PageResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link JobQueryApplicationService} 的分页分支测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class JobQueryApplicationServiceTest {

    private final JobApplicationService jobApplicationService = mock(JobApplicationService.class);

    private final JobQueryApplicationService service = new JobQueryApplicationService(jobApplicationService);

    /**
     * 无筛选条件时查询全部任务。
     */
    @Test
    void pageWithoutFiltersUsesUnfilteredQuery() {
        when(jobApplicationService.getJobPage(1, 10)).thenReturn(List.of());
        when(jobApplicationService.countJobs()).thenReturn(0L);

        PageResult<JobResponse> result = service.page(null, null, null, null, null);

        assertThat(result.getTotal()).isZero();
        verify(jobApplicationService, never()).getJobPageByCondition(
                any(), any(), any(), anyInt(), anyInt());
    }

    /**
     * 任一筛选条件非空时使用条件查询。
     */
    @Test
    void pageWithFiltersUsesConditionalQuery() {
        when(jobApplicationService.getJobPageByCondition("backup", null, 1, 2, 5)).thenReturn(List.of());
        when(jobApplicationService.countJobsByCondition("backup", null, 1)).thenReturn(3L);

        PageResult<JobResponse> result = service.page(2, 5, "backup", null, 1);

        assertThat(result.getTotal()).isEqualTo(3L);
        verify(jobApplicationService).getJobPageByCondition("backup", null, 1, 2, 5);
        verify(jobApplicationService).countJobsByCondition("backup", null, 1);
    }

    /**
     * 无筛选条件时查询全部日志。
     */
    @Test
    void logPageWithoutFiltersUsesUnfilteredQuery() {
        when(jobApplicationService.getJobLogPage(1, 10)).thenReturn(List.of());
        when(jobApplicationService.countJobLogs()).thenReturn(0L);

        PageResult<JobLogResponse> result = service.logPage(null, null, null, null, null, null, null, null);

        assertThat(result.getTotal()).isZero();
        verify(jobApplicationService, never()).getJobLogPageByCondition(
                any(), any(), any(), any(), any(), any(), anyInt(), anyInt());
    }

    /**
     * 带任务 ID 时使用条件查询。
     */
    @Test
    void logPageWithJobIdUsesConditionalQuery() {
        when(jobApplicationService.getJobLogPageByCondition(7L, null, null, null, null, null, 2, 5))
                .thenReturn(List.of());
        when(jobApplicationService.countJobLogsByCondition(7L, null, null, null, null, null))
                .thenReturn(3L);

        PageResult<JobLogResponse> result = service.logPage(2, 5, 7L, null, null, null, null, null);

        assertThat(result.getTotal()).isEqualTo(3L);
        verify(jobApplicationService).getJobLogPageByCondition(7L, null, null, null, null, null, 2, 5);
        verify(jobApplicationService).countJobLogsByCondition(7L, null, null, null, null, null);
    }
}
