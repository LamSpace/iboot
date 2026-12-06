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
import com.iboot.job.application.service.backup.BackupSummary;
import com.iboot.job.infrastructure.agent.AgentTriggerClient;
import com.iboot.job.infrastructure.config.ApiVersionConfig;
import com.iboot.kernel.logging.Log;
import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenUtil;
import com.iboot.kernel.web.PageResult;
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

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 智能体任务与备份工具内部接口测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = InternalAgentToolJobController.class)
@Import({ApiVersionConfig.class, InternalAgentToolJobControllerTest.SecurityTestConfig.class})
class InternalAgentToolJobControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JobApplicationService jobApplicationService;

    @MockitoBean
    private JobQueryApplicationService jobQueryApplicationService;

    @MockitoBean
    private BackupApplicationService backupApplicationService;

    @MockitoBean
    private AgentTriggerClient agentTriggerClient;

    @MockitoBean
    private JwtTokenUtil jwtTokenUtil;

    @MockitoBean
    private JwtSecurityConfig jwtSecurityConfig;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 缺少登录态时返回 401。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void listWithoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/internal/agent-tools/job/list"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * 缺少权限时返回 403。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void listWithoutPermissionReturns403() throws Exception {
        mockMvc.perform(get("/internal/agent-tools/job/list")
                        .with(authentication(auth("other:list"))))
                .andExpect(status().isForbidden());
    }

    /**
     * 具备权限时返回任务分页结果。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void listReturnsPage() throws Exception {
        when(jobQueryApplicationService.page(anyInt(), anyInt(), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(), 0L, 1, 10));

        mockMvc.perform(get("/internal/agent-tools/job/list")
                        .with(authentication(auth("job:list"))))
                .andExpect(status().isOk());
    }

    /**
     * 备份概览返回成功结构。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void backupSummaryReturnsSummary() throws Exception {
        when(backupApplicationService.summary()).thenReturn(new BackupSummary(true, 0, 0, null));

        mockMvc.perform(get("/internal/agent-tools/job/backups/summary")
                        .with(authentication(auth("backup:record:list"))))
                .andExpect(status().isOk());
    }

    /**
     * 备份概览缺少权限时返回 403。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void backupSummaryWithoutPermissionReturns403() throws Exception {
        mockMvc.perform(get("/internal/agent-tools/job/backups/summary")
                        .with(authentication(auth("other:list"))))
                .andExpect(status().isForbidden());
    }

    /**
     * 任务日志返回分页结果。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void logsReturnsPage() throws Exception {
        when(jobQueryApplicationService.logPage(anyInt(), anyInt(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(), 0L, 1, 10));

        mockMvc.perform(get("/internal/agent-tools/job/7/logs")
                        .with(authentication(auth("job:log"))))
                .andExpect(status().isOk());
    }

    /**
     * 任务日志缺少权限时返回 403。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void logsWithoutPermissionReturns403() throws Exception {
        mockMvc.perform(get("/internal/agent-tools/job/7/logs")
                        .with(authentication(auth("other:log"))))
                .andExpect(status().isForbidden());
    }

    /**
     * 立即执行任务调用应用服务。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void runInvokesJobService() throws Exception {
        mockMvc.perform(post("/internal/agent-tools/job/7/run")
                        .with(authentication(auth("job:run"))))
                .andExpect(status().isOk());

        verify(jobApplicationService).runJob(7L);
        verifyNoInteractions(agentTriggerClient);
    }

    /**
     * 服务主体只读 scope 不能调用内部写端点。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void servicePrincipalWithoutRunPermissionIsForbidden() throws Exception {
        mockMvc.perform(post("/internal/agent-tools/job/7/run")
                        .with(authentication(auth("job:log"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(jobApplicationService);
    }

    /**
     * 写端点带智能体工具审计标题。
     *
     * @throws Exception 反射读取方法失败时抛出
     */
    @Test
    void writeEndpointsAreAudited() throws Exception {
        Log trigger = InternalAgentToolJobController.class.getMethod("triggerBackup").getAnnotation(Log.class);
        Log run = InternalAgentToolJobController.class.getMethod("run", Long.class).getAnnotation(Log.class);

        assertThat(trigger).isNotNull();
        assertThat(trigger.title()).startsWith("智能体工具-");
        assertThat(run).isNotNull();
        assertThat(run.title()).startsWith("智能体工具-");
    }

    private static Authentication auth(final String... authorities) {
        return new UsernamePasswordAuthenticationToken("tester", "n/a",
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
    }

    /**
     * 测试用安全配置。
     */
    @org.springframework.boot.test.context.TestConfiguration
    @EnableWebSecurity
    @EnableMethodSecurity
    static class SecurityTestConfig {

        /**
         * 未认证请求返回 401，认证后由方法级权限判定。
         *
         * @param http 安全配置
         * @return 过滤链
         * @throws Exception 配置失败时抛出
         */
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
