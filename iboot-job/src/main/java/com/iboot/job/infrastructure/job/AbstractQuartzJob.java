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
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.LocalDateTime;

/**
 * Quartz 任务执行基类。
 *
 * <p>负责构建任务上下文、调用子类的 {@code doExecute} 并记录执行日志；失败日志保存成功后
 * 交给 {@link JobFailureAnalysisService} 异步分析。允许并发和禁止并发两种实现共享该流程。
 *
 * @author iBoot Team
 * @since 1.0.0
 * @see QuartzJobExecution
 * @see QuartzDisallowConcurrentExecution
 */
public abstract class AbstractQuartzJob implements org.quartz.Job {

    private static final Logger log = LoggerFactory.getLogger(AbstractQuartzJob.class);

    /**
     * 线程本地变量
     */
    private static final ThreadLocal<LocalDateTime> THREAD_LOCAL = new ThreadLocal<>();

    @Override
    /**
     * 执行 Quartz 任务并记录执行日志。
     *
     * @param context Quartz 执行上下文
     */
    public void execute(JobExecutionContext context) {
        Job job = (Job) context.getMergedJobDataMap().get(ScheduleConstants.TASK_PROPERTIES);
        try {
            before(context, job);
            doExecute(context, job);
            after(context, job, null);
        } catch (Exception e) {
            log.error("任务执行异常 - 任务名称: {}", job.getJobName(), e);
            after(context, job, e);
        }
    }

    /**
     * 执行前
     */
    protected void before(JobExecutionContext context, Job job) {
        THREAD_LOCAL.set(LocalDateTime.now());
    }

    /**
     * 执行后
     */
    protected void after(JobExecutionContext context, Job job, Exception e) {
        LocalDateTime startTime = THREAD_LOCAL.get();
        THREAD_LOCAL.remove();

        final JobLog jobLog = new JobLog();
        jobLog.setJobId(job.getId());
        jobLog.setJobName(job.getJobName());
        jobLog.setJobGroup(job.getJobGroup());
        jobLog.setInvokeTarget(job.getInvokeTarget());
        jobLog.setStartTime(startTime);
        jobLog.setEndTime(LocalDateTime.now());

        long runTime = java.time.Duration.between(startTime, jobLog.getEndTime()).toMillis();
        jobLog.setCostTime(runTime);

        if (e != null) {
            jobLog.setStatus(JobLog.STATUS_FAIL);
            String errorMsg = getExceptionMessage(e);
            jobLog.setJobMessage("执行失败");
            jobLog.setExceptionInfo(errorMsg.length() > 2000 ? errorMsg.substring(0, 2000) : errorMsg);
        } else {
            jobLog.setStatus(JobLog.STATUS_SUCCESS);
            jobLog.setJobMessage("执行成功");
        }

        // 异步保存日志；失败分析必须在日志落库并拿到 ID 后进行
        JobLog saved = saveJobLog(jobLog);
        if (e != null && saved != null && saved.getId() != null) {
            analyzeFailure(saved);
        }
    }

    /**
     * 保存任务执行日志。
     *
     * @param jobLog 待保存日志
     * @return 保存后的日志；保存失败时返回 {@code null}
     */
    private JobLog saveJobLog(JobLog jobLog) {
        try {
            JobLogRepository jobLogRepository = SpringUtils.getBean(JobLogRepository.class);
            return jobLogRepository.save(jobLog);
        } catch (Exception e) {
            log.error("保存任务执行日志失败", e);
            return null;
        }
    }

    /**
     * 触发失败分析；任何异常都不能影响任务执行结果。
     *
     * @param jobLog 已保存的失败日志
     */
    private void analyzeFailure(JobLog jobLog) {
        try {
            JobFailureAnalysisService service = SpringUtils.getBean(JobFailureAnalysisService.class);
            service.analyze(jobLog);
        } catch (Exception e) {
            log.warn("任务失败分析入口不可用：jobId={}, logId={}", jobLog.getJobId(), jobLog.getId(), e);
        }
    }

    /**
     * 获取异常信息
     */
    private String getExceptionMessage(Throwable e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw, true));
        return sw.toString();
    }

    /**
     * 执行方法，由子类重载
     *
     * @param context 工作执行上下文对象
     * @param job     系统计划任务
     *
     * @throws Exception 执行过程中的异常
     */
    protected abstract void doExecute(JobExecutionContext context, Job job) throws Exception;

}
