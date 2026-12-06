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
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.impl.StdSchedulerFactory;
import org.springframework.context.ApplicationContext;

import java.util.Properties;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Quartz 失败执行与服务主体分析的集成测试。
 *
 * <p>使用 RAMJobStore 启动真实 Quartz 调度器，执行一个必然失败的任务，验证失败日志保存后
 * 仍会调用分析服务；不依赖数据库或 AI 服务。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class QuartzJobExecutionTest {

    private Scheduler scheduler;

    private JobLogRepository jobLogRepository;

    private JobFailureAnalysisService analysisService;

    @BeforeEach
    void setUp() throws Exception {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        jobLogRepository = mock(JobLogRepository.class);
        analysisService = mock(JobFailureAnalysisService.class);
        when(applicationContext.getBean(JobLogRepository.class)).thenReturn(jobLogRepository);
        when(applicationContext.getBean(JobFailureAnalysisService.class)).thenReturn(analysisService);
        when(jobLogRepository.save(any())).thenAnswer(invocation -> {
            JobLog log = invocation.getArgument(0);
            log.setId(99L);
            return log;
        });
        new SpringUtils().setApplicationContext(applicationContext);

        Properties properties = new Properties();
        properties.setProperty("org.quartz.scheduler.instanceName", "job-failure-test");
        properties.setProperty("org.quartz.threadPool.threadCount", "1");
        properties.setProperty("org.quartz.jobStore.class", "org.quartz.simpl.RAMJobStore");
        scheduler = new StdSchedulerFactory(properties).getScheduler();
        scheduler.start();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (scheduler != null) {
            scheduler.shutdown(true);
        }
        new SpringUtils().setApplicationContext(null);
    }

    @Test
    void failedQuartzJobTriggersAnalysis() throws Exception {
        Job job = new Job();
        job.setId(7L);
        job.setJobName("failure");
        job.setJobGroup("DEFAULT");
        job.setInvokeTarget("missingBean.run");

        JobDataMap data = new JobDataMap();
        data.put(ScheduleConstants.TASK_PROPERTIES, job);
        JobDetail detail = JobBuilder.newJob(QuartzJobExecution.class)
                .withIdentity("failure", "DEFAULT")
                .usingJobData(data)
                .build();
        Trigger trigger = TriggerBuilder.newTrigger()
                .withIdentity("failure-trigger", "DEFAULT")
                .startNow()
                .build();
        scheduler.scheduleJob(detail, trigger);

        verify(analysisService, timeout(10_000)).analyze(any());
    }
}
