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
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务失败分析服务测试。
 *
 * <p>覆盖开关、日志 ID、冷却、每日上限、Redis 失败关闭与触发参数。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class JobFailureAnalysisServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-06T00:00:00Z");

    private AgentTriggerClient triggerClient;

    private AgentTriggerProperties properties;

    private StringRedisTemplate redisTemplate;

    private ValueOperations<String, String> values;

    private SimpleMeterRegistry meterRegistry;

    private JobFailureAnalysisService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        triggerClient = mock(AgentTriggerClient.class);
        properties = new AgentTriggerProperties();
        properties.setEnabled(true);
        properties.getFailure().setEnabled(true);
        properties.getFailure().setCooldownSeconds(600);
        properties.getFailure().setDailyLimit(1);
        redisTemplate = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        meterRegistry = new SimpleMeterRegistry();
        service = new JobFailureAnalysisService(triggerClient, properties, redisTemplate,
                meterRegistry, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void triggersOnceWithReferences() {
        when(values.setIfAbsent(eq("iboot:job:failure:analysis:cooldown:7"), eq("1"), any(Duration.class)))
                .thenReturn(true);
        when(values.increment("iboot:job:failure:analysis:daily:7:20261206")).thenReturn(1L);

        service.analyze(log(99L));

        verify(triggerClient).triggerService(AgentTriggerEvent.JOB_FAILED, "7", "job:failed:7:99",
                Map.of("jobId", "7", "logId", "99"));
    }

    @Test
    void skipsWhenFailureAnalysisDisabled() {
        properties.getFailure().setEnabled(false);

        service.analyze(log(99L));

        verify(triggerClient, never()).triggerService(any(), anyString(), anyString(), any());
    }

    @Test
    void skipsWithoutLogId() {
        service.analyze(log(null));

        verify(triggerClient, never()).triggerService(any(), anyString(), anyString(), any());
    }

    @Test
    void suppressesDuringCooldown() {
        when(values.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(false);

        service.analyze(log(99L));

        verify(triggerClient, never()).triggerService(any(), anyString(), anyString(), any());
        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_FAILED").tag("result", "suppressed").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void suppressesAfterDailyLimit() {
        when(values.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true);
        when(values.increment(anyString())).thenReturn(2L);

        service.analyze(log(99L));

        verify(triggerClient, never()).triggerService(any(), anyString(), anyString(), any());
        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_FAILED").tag("result", "suppressed").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void redisFailureDoesNotThrow() {
        when(values.setIfAbsent(anyString(), eq("1"), any(Duration.class)))
                .thenThrow(new IllegalStateException("redis down"));

        assertThatCode(() -> service.analyze(log(99L))).doesNotThrowAnyException();

        verify(triggerClient, never()).triggerService(any(), anyString(), anyString(), any());
        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_FAILED").tag("result", "unavailable").counter().count())
                .isEqualTo(1.0);
    }

    private JobLog log(Long id) {
        JobLog log = new JobLog();
        log.setId(id);
        log.setJobId(7L);
        log.setJobName("demo");
        return log;
    }
}
