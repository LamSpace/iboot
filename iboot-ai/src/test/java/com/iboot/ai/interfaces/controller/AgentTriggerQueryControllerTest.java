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
import com.iboot.ai.interfaces.advisor.AiExceptionHandler;
import com.iboot.ai.interfaces.dto.AgentTriggerView;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 声明式触发查询接口测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = AgentTriggerController.class,
        properties = {"iboot.ai.agent.enabled=true", "iboot.ai.agent.triggers.enabled=true"})
@Import({AiExceptionHandler.class, AgentTriggerQueryControllerTest.SecurityTestConfig.class})
class AgentTriggerQueryControllerTest {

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
        mockMvc.perform(get("/api/ai/agent/triggers/10"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void withoutPermissionReturns403() throws Exception {
        mockMvc.perform(get("/api/ai/agent/triggers/10")
                        .with(authentication(auth("other:permission")))
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void findReturnsView() throws Exception {
        when(triggerService.find(any(), eq(10L))).thenReturn(view());

        mockMvc.perform(get("/api/ai/agent/triggers/10")
                        .with(authentication(auth("ai:agent:use")))
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.resultText").value("分析完成"));
    }

    @Test
    void missingTriggerReturns404() throws Exception {
        when(triggerService.find(any(), eq(10L)))
                .thenThrow(new AgentTriggerException(404, "trigger_not_found", "触发记录不存在"));

        mockMvc.perform(get("/api/ai/agent/triggers/10")
                        .with(authentication(auth("ai:agent:use")))
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("trigger_not_found"));
    }

    @Test
    void listBySourceRefReturnsViews() throws Exception {
        when(triggerService.list(any(), eq("workflow"), eq("42"))).thenReturn(List.of(view()));

        mockMvc.perform(get("/api/ai/agent/triggers")
                        .param("source", "workflow")
                        .param("sourceRef", "42")
                        .with(authentication(auth("ai:agent:use")))
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10));
    }

    @Test
    void jobLogUserCanListTriggerRecords() throws Exception {
        when(triggerService.list(any(), eq("job"), eq("42"))).thenReturn(List.of(view()));

        mockMvc.perform(get("/api/ai/agent/triggers")
                        .param("source", "job")
                        .param("sourceRef", "42")
                        .with(authentication(auth("job:log")))
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10));
    }

    private AgentTriggerView view() {
        return new AgentTriggerView(10L, "workflow", "APPROVAL_APPROVED", "42", 1L, "user", "7", 20L,
                "COMPLETED", "分析完成", null, LocalDateTime.now(), LocalDateTime.now());
    }

    private static Authentication auth(String... authorities) {
        Map<String, Object> principal = Map.of("userId", 7L, "username", "alice");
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
