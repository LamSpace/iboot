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

package com.iboot.job.infrastructure.job;

import com.iboot.job.application.service.JobFailureAnalysisService;
import com.iboot.job.common.util.SpringUtils;
import com.iboot.job.domain.job.model.Job;
import com.iboot.job.domain.job.model.JobLog;
import com.iboot.job.domain.job.repository.JobLogRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionContext;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Quartz 任务失败钩子测试。
 *
 * <p>验证失败日志保存成功后才触发分析、成功与保存失败不触发，以及分析异常不影响任务结果。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AbstractQuartzJobTest {

    private ApplicationContext applicationContext;

    private JobLogRepository jobLogRepository;

    private JobFailureAnalysisService analysisService;

    @BeforeEach
    void setUp() {
        applicationContext = mock(ApplicationContext.class);
        jobLogRepository = mock(JobLogRepository.class);
        analysisService = mock(JobFailureAnalysisService.class);
        when(applicationContext.getBean(JobLogRepository.class)).thenReturn(jobLogRepository);
        when(applicationContext.getBean(JobFailureAnalysisService.class)).thenReturn(analysisService);
        new SpringUtils().setApplicationContext(applicationContext);
    }

    @AfterEach
    void tearDown() {
        new SpringUtils().setApplicationContext(null);
    }

    @Test
    void failureTriggersAnalysisAfterSaved() {
        when(jobLogRepository.save(any())).thenAnswer(invocation -> {
            JobLog log = invocation.getArgument(0);
            log.setId(99L);
            return log;
        });

        new TestJob(true).execute(context());

        verify(analysisService).analyze(argThat(log -> log.getId() == 99L));
    }

    @Test
    void successDoesNotTriggerAnalysis() {
        when(jobLogRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        new TestJob(false).execute(context());

        verify(analysisService, never()).analyze(any());
    }

    @Test
    void saveFailureDoesNotTriggerAnalysis() {
        when(jobLogRepository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertThatCode(() -> new TestJob(true).execute(context())).doesNotThrowAnyException();

        verify(analysisService, never()).analyze(any());
    }

    @Test
    void analysisFailureDoesNotAffectJob() {
        when(jobLogRepository.save(any())).thenAnswer(invocation -> {
            JobLog log = invocation.getArgument(0);
            log.setId(99L);
            return log;
        });
        doThrow(new IllegalStateException("ai down")).when(analysisService).analyze(any());

        assertThatCode(() -> new TestJob(true).execute(context())).doesNotThrowAnyException();
    }

    private JobExecutionContext context() {
        JobExecutionContext context = mock(JobExecutionContext.class);
        JobDataMap dataMap = new JobDataMap();
        dataMap.put(ScheduleConstants.TASK_PROPERTIES, job());
        when(context.getMergedJobDataMap()).thenReturn(dataMap);
        return context;
    }

    private Job job() {
        Job job = new Job();
        job.setId(7L);
        job.setJobName("demo");
        job.setJobGroup("DEFAULT");
        job.setInvokeTarget("missing.run");
        return job;
    }

    private static class TestJob extends AbstractQuartzJob {

        private final boolean fail;

        TestJob(boolean fail) {
            this.fail = fail;
        }

        @Override
        protected void doExecute(JobExecutionContext context, Job job) {
            if (fail) {
                throw new IllegalStateException("boom");
            }
        }
    }
}
