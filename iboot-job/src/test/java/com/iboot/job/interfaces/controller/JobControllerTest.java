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
import com.iboot.job.domain.job.model.Job;
import com.iboot.job.domain.job.model.JobLog;
import com.iboot.job.infrastructure.agent.AgentTriggerClient;
import com.iboot.job.infrastructure.config.ApiVersionConfig;
import com.iboot.job.interfaces.advisor.CloudEventResponseBodyAdvice;
import com.iboot.kernel.agent.AgentTriggerEvent;
import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 定时任务控制器测试。
 *
 * <p>覆盖“分析最近一次执行”的权限、最近日志校验与触发调用；其余接口由既有契约测试覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = JobController.class)
@Import({ApiVersionConfig.class, CloudEventResponseBodyAdvice.class,
        com.iboot.kernel.web.GlobalExceptionHandler.class,
        JobControllerTest.SecurityTestConfig.class})
class JobControllerTest {

    private static final String VERSION_HEADER = "Accept-Version";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JobApplicationService jobApplicationService;

    @MockitoBean
    private JobQueryApplicationService jobQueryApplicationService;

    @MockitoBean
    private AgentTriggerClient agentTriggerClient;

    @MockitoBean
    private JwtTokenUtil jwtTokenUtil;

    @MockitoBean
    private JwtSecurityConfig jwtSecurityConfig;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    @Test
    void analyzeTriggersOnce() throws Exception {
        when(jobApplicationService.getJobById(7L)).thenReturn(Optional.of(job()));
        when(jobApplicationService.findLatestLog(7L)).thenReturn(Optional.of(log(99L)));

        mockMvc.perform(post("/api/job/7/analyze")
                        .with(authentication(auth("job:log")))
                        .header(VERSION_HEADER, "1"))
                .andExpect(status().isOk());

        verify(agentTriggerClient).trigger(AgentTriggerEvent.JOB_ANALYZE_REQUESTED, "7",
                "job:analyze:7:99", Map.of("jobId", "7", "logId", "99"));
    }

    @Test
    void analyzeWithoutLogReturns400() throws Exception {
        when(jobApplicationService.getJobById(7L)).thenReturn(Optional.of(job()));
        when(jobApplicationService.findLatestLog(7L)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/job/7/analyze")
                        .with(authentication(auth("job:log")))
                        .header(VERSION_HEADER, "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        verify(agentTriggerClient, never()).trigger(anyEvent(), anyString(), anyString(), anyMap());
    }

    @Test
    void analyzeRequiresLogPermission() throws Exception {
        mockMvc.perform(post("/api/job/7/analyze")
                        .with(authentication(auth("job:list")))
                        .header(VERSION_HEADER, "1"))
                .andExpect(status().isForbidden());
    }

    private Job job() {
        Job job = new Job();
        job.setId(7L);
        return job;
    }

    private JobLog log(long id) {
        JobLog log = new JobLog();
        log.setId(id);
        return log;
    }

    private static Authentication auth(String... authorities) {
        return new UsernamePasswordAuthenticationToken("tester", "n/a",
                List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList());
    }

    private static AgentTriggerEvent anyEvent() {
        return org.mockito.ArgumentMatchers.any(AgentTriggerEvent.class);
    }

    private static String anyString() {
        return org.mockito.ArgumentMatchers.anyString();
    }

    private static Map<String, String> anyMap() {
        return org.mockito.ArgumentMatchers.anyMap();
    }

    @org.springframework.boot.test.context.TestConfiguration
    @EnableWebSecurity
    @EnableMethodSecurity
    static class SecurityTestConfig {

        @Bean
        SecurityFilterChain securityFilterChain(final HttpSecurity http) throws Exception {
            http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
                    .exceptionHandling(handling -> handling.authenticationEntryPoint(
                            (request, response, exception) -> response.setStatus(401)));
            return http.build();
        }
    }
}
