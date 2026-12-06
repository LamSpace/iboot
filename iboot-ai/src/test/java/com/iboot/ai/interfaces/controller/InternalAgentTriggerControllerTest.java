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

package com.iboot.ai.interfaces.controller;

import com.iboot.ai.application.service.agent.AgentTriggerApplicationService;
import com.iboot.ai.application.service.agent.AgentTriggerException;
import com.iboot.ai.application.service.agent.AgentTriggerResult;
import com.iboot.ai.domain.agent.AgentTriggerStatus;
import com.iboot.ai.interfaces.advisor.AiExceptionHandler;
import com.iboot.kernel.security.Constants;
import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.MediaType;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 集群内声明式触发控制器测试。
 *
 * <p>覆盖登录态、权限、无操作、接受、幂等与拒绝状态；服务层行为由应用服务测试覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = InternalAgentTriggerController.class,
        properties = {"iboot.ai.agent.enabled=true", "iboot.ai.agent.triggers.enabled=true"})
@Import({AiExceptionHandler.class, InternalAgentTriggerControllerTest.SecurityTestConfig.class})
class InternalAgentTriggerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AgentTriggerApplicationService triggerService;

    @MockitoBean
    private JwtTokenUtil jwtTokenUtil;

    @MockitoBean
    private JwtSecurityConfig jwtSecurityConfig;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    @Test
    void withoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(post("/internal/agent-triggers/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void withoutPermissionReturns403() throws Exception {
        mockMvc.perform(post("/internal/agent-triggers/runs")
                        .with(authentication(auth("other:permission")))
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody()))
                .andExpect(status().isForbidden());
    }

    @Test
    void noDefinitionReturns204() throws Exception {
        when(triggerService.trigger(any(), eq("iboot-workflow"), any())).thenReturn(AgentTriggerResult.none());

        mockMvc.perform(post("/internal/agent-triggers/runs")
                        .with(authentication(auth("ai:agent:use")))
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody()))
                .andExpect(status().isNoContent());
    }

    @Test
    void acceptedReturns202() throws Exception {
        when(triggerService.trigger(any(), eq("iboot-workflow"), any()))
                .thenReturn(new AgentTriggerResult(10L, 20L, AgentTriggerStatus.RECEIVED, false));

        mockMvc.perform(post("/internal/agent-triggers/runs")
                        .with(authentication(auth("ai:agent:use")))
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.triggerId").value(10))
                .andExpect(jsonPath("$.runId").value(20))
                .andExpect(jsonPath("$.status").value("RECEIVED"));
    }

    @Test
    void duplicateReturns200() throws Exception {
        when(triggerService.trigger(any(), eq("iboot-workflow"), any()))
                .thenReturn(new AgentTriggerResult(10L, 20L, AgentTriggerStatus.COMPLETED, false));

        mockMvc.perform(post("/internal/agent-triggers/runs")
                        .with(authentication(auth("ai:agent:use")))
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void rejectedTriggerReturnsStableError() throws Exception {
        when(triggerService.trigger(any(), eq("iboot-workflow"), any()))
                .thenThrow(new AgentTriggerException(409, "agent_trigger_requires_read_only", "只允许只读工具"));

        mockMvc.perform(post("/internal/agent-triggers/runs")
                        .with(authentication(auth("ai:agent:use")))
                        .header("Authorization", "Bearer token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("agent_trigger_requires_read_only"));
    }

    @Test
    void servicePrincipalUsesClientIdAsCaller() throws Exception {
        when(triggerService.trigger(any(), eq("iboot-job"), any()))
                .thenReturn(new AgentTriggerResult(10L, 20L, AgentTriggerStatus.RECEIVED, false));

        mockMvc.perform(post("/internal/agent-triggers/runs")
                        .with(authentication(serviceAuth("ai:agent:use")))
                        .header("Authorization", "Bearer service-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"event":"JOB_FAILED","sourceRef":"42","eventId":"job:failed:42:99",
                                 "variables":{"jobId":"42","logId":"99"}}
                                """))
                .andExpect(status().isAccepted());

        verify(triggerService).trigger(any(), eq("iboot-job"), any());
    }

    private String requestBody() {
        return """
                {"event":"APPROVAL_APPROVED","sourceRef":"42","eventId":"evt-1",
                 "variables":{"applicationId":"42"}}
                """;
    }

    private static Authentication auth(String... authorities) {
        Map<String, Object> principal = Map.of(
                "userId", 7L,
                "username", "alice",
                Constants.ACT, Map.of("sub", "iboot-workflow"));
        return new UsernamePasswordAuthenticationToken(principal, null,
                List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList());
    }

    private static Authentication serviceAuth(String... authorities) {
        Map<String, Object> principal = Map.of(
                "userId", 0L,
                "username", "iboot-job",
                Constants.PRINCIPAL_TYPE, Constants.PRINCIPAL_TYPE_SERVICE,
                Constants.CLIENT_ID, "iboot-job");
        return new UsernamePasswordAuthenticationToken(principal, null,
                List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList());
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
