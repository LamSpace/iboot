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

import com.iboot.ai.application.service.mcp.McpNotFoundException;
import com.iboot.ai.application.service.mcp.McpServerApplicationService;
import com.iboot.ai.domain.mcp.McpServer;
import com.iboot.ai.domain.mcp.McpTransport;
import com.iboot.ai.interfaces.advisor.AiExceptionHandler;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@link McpServerController} 的接口测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = McpServerController.class, properties = "iboot.ai.mcp.enabled=true")
@Import({AiExceptionHandler.class, McpServerControllerTest.SecurityTestConfig.class})
class McpServerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private McpServerApplicationService service;

    @MockitoBean
    private JwtTokenUtil jwtTokenUtil;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 缺少 ai:mcp:manage 时返回 403。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void rejectsWithoutManagePermission() throws Exception {
        mockMvc.perform(get("/api/ai/mcp/servers").with(authentication(auth("ai:agent:manage"))))
                .andExpect(status().isForbidden());
    }

    /**
     * 创建服务返回配置但不包含令牌字段。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void createsServerWithoutTokenField() throws Exception {
        when(service.create(any(), anyString())).thenReturn(server());

        mockMvc.perform(post("/api/ai/mcp/servers")
                        .with(authentication(auth("ai:mcp:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"fake","url":"https://example.com/sse","transport":"SSE",
                                 "enabled":true,"headers":{"X-Tenant":"demo"},
                                 "authHeaderName":"Authorization","authEnvVar":"MCP_TOKEN",
                                 "authPrefix":"Bearer ","allowedTools":["echo"],
                                 "readOnlyTools":["echo"],"requestTimeoutSeconds":30}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("fake"))
                .andExpect(jsonPath("$.authEnvVar").value("MCP_TOKEN"))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.authToken").doesNotExist());
    }

    /**
     * stdio 传输无法绑定，返回 400。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void rejectsStdioTransport() throws Exception {
        mockMvc.perform(post("/api/ai/mcp/servers")
                        .with(authentication(auth("ai:mcp:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"fake","url":"https://example.com/sse","transport":"STDIO",
                                 "enabled":true}
                                """))
                .andExpect(status().isBadRequest());
    }

    /**
     * 刷新失败仍返回服务视图与错误原因。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void returnsLastErrorAfterRefreshFailure() throws Exception {
        when(service.refresh(9L)).thenReturn(server());

        mockMvc.perform(post("/api/ai/mcp/servers/9/refresh")
                        .with(authentication(auth("ai:mcp:manage"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastError").value("connect timeout"));
    }

    /**
     * 不存在的服务返回 404。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void missingServerMapsToNotFound() throws Exception {
        when(service.get(9L)).thenThrow(new McpNotFoundException("MCP 服务不存在"));

        mockMvc.perform(get("/api/ai/mcp/servers/9").with(authentication(auth("ai:mcp:manage"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("mcp_server_not_found"));
    }

    private McpServer server() {
        return new McpServer(9L, "fake", "https://example.com/sse", McpTransport.SSE, true,
                Map.of("X-Tenant", "demo"), "Authorization", "MCP_TOKEN", "Bearer ",
                Set.of("echo"), Set.of("echo"), List.of(), LocalDateTime.now(), LocalDateTime.now(),
                "connect timeout", 30, "admin", LocalDateTime.now(), null);
    }

    private Authentication auth(String authority) {
        return new UsernamePasswordAuthenticationToken(
                Map.of("userId", 1L, "username", "tester"), null,
                List.of(new SimpleGrantedAuthority(authority)));
    }

    /**
     * 测试安全配置。
     */
    @org.springframework.boot.test.context.TestConfiguration
    @EnableWebSecurity
    @EnableMethodSecurity
    static class SecurityTestConfig {

        /**
         * 放行请求，权限由方法级注解校验。
         *
         * @param http 安全配置
         * @return 过滤链
         * @throws Exception 配置失败时抛出
         */
        @Bean
        SecurityFilterChain securityFilterChain(final HttpSecurity http) throws Exception {
            http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
            return http.build();
        }
    }
}
