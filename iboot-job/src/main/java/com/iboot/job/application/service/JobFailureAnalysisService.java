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

import com.iboot.job.domain.job.model.JobLog;
import com.iboot.job.infrastructure.agent.AgentTriggerClient;
import com.iboot.job.infrastructure.config.AgentTriggerProperties;
import com.iboot.kernel.agent.AgentTriggerEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * 任务失败自动分析服务。
 *
 * <p>在失败日志保存成功后尝试以服务主体触发只读智能体。冷却与每日上限在本地共享存储中
 * 判断，命中抑制时不会产生任何 AI 请求；任何异常都只记录指标与日志，不影响任务执行结果。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
public class JobFailureAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(JobFailureAnalysisService.class);

    private static final String COOLDOWN_PREFIX = "iboot:job:failure:analysis:cooldown:";

    private static final String DAILY_PREFIX = "iboot:job:failure:analysis:daily:";

    private static final String METRIC = "iboot.agent.trigger.client";

    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;

    private final AgentTriggerClient triggerClient;

    private final AgentTriggerProperties properties;

    private final StringRedisTemplate redisTemplate;

    private final MeterRegistry meterRegistry;

    private final Clock clock;

    /**
     * 创建失败分析服务。
     *
     * @param triggerClient 触发客户端
     * @param properties    触发配置
     * @param redisTemplate 共享存储模板
     * @param meterRegistry 指标注册表
     */
    @Autowired
    public JobFailureAnalysisService(AgentTriggerClient triggerClient,
                                     AgentTriggerProperties properties,
                                     StringRedisTemplate redisTemplate,
                                     MeterRegistry meterRegistry) {
        this(triggerClient, properties, redisTemplate, meterRegistry, Clock.systemDefaultZone());
    }

    JobFailureAnalysisService(AgentTriggerClient triggerClient, AgentTriggerProperties properties,
                              StringRedisTemplate redisTemplate, MeterRegistry meterRegistry, Clock clock) {
        this.triggerClient = triggerClient;
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    /**
     * 分析一次失败的任务执行。
     *
     * <p>只有失败日志、开关开启且冷却与每日上限均允许时才上报；方法不向调用方抛出异常。
     *
     * @param jobLog 已保存的执行日志
     */
    public void analyze(JobLog jobLog) {
        if (!properties.isEnabled() || !properties.getFailure().isEnabled()
                || jobLog == null || jobLog.getId() == null || jobLog.getJobId() == null) {
            return;
        }
        long jobId = jobLog.getJobId();
        try {
            if (!acquireCooldown(jobId)) {
                count("suppressed");
                log.debug("任务失败分析处于冷却期：jobId={}", jobId);
                return;
            }
            if (!underDailyLimit(jobId)) {
                count("suppressed");
                log.debug("任务失败分析达到每日上限：jobId={}", jobId);
                return;
            }
            triggerClient.triggerService(AgentTriggerEvent.JOB_FAILED, String.valueOf(jobId),
                    "job:failed:" + jobId + ":" + jobLog.getId(),
                    Map.of("jobId", String.valueOf(jobId), "logId", String.valueOf(jobLog.getId())));
        } catch (RuntimeException e) {
            count("unavailable");
            log.warn("任务失败分析触发失败：jobId={}, logId={}", jobId, jobLog.getId(), e);
        }
    }

    private boolean acquireCooldown(long jobId) {
        long seconds = Math.max(1L, properties.getFailure().getCooldownSeconds());
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(COOLDOWN_PREFIX + jobId, "1",
                Duration.ofSeconds(seconds));
        return Boolean.TRUE.equals(acquired);
    }

    private boolean underDailyLimit(long jobId) {
        int limit = Math.max(1, properties.getFailure().getDailyLimit());
        String key = DAILY_PREFIX + jobId + ":" + LocalDate.now(clock).format(DAY_FORMAT);
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, Duration.ofDays(1));
        }
        return count == null || count <= limit;
    }

    private void count(String result) {
        Counter.builder(METRIC)
                .tag("event", AgentTriggerEvent.JOB_FAILED.name())
                .tag("result", result)
                .register(meterRegistry)
                .increment();
    }
}
