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

package com.iboot.system.interfaces.controller;

import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenUtil;
import com.iboot.kernel.web.PageResult;
import com.iboot.system.application.service.BusinessMetricsService;
import com.iboot.system.application.service.UserQueryApplicationService;
import com.iboot.system.common.util.MonitorUtils;
import com.iboot.system.infrastructure.config.ApiVersionConfig;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 智能体用户工具内部接口测试。
 *
 * <p>验证登录态、{@code user:list} 权限与成功响应；工具端点本身不依赖版本头。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = InternalAgentToolUserController.class)
@Import({ApiVersionConfig.class, MonitorUtils.class, InternalAgentToolUserControllerTest.SecurityTestConfig.class})
class InternalAgentToolUserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserQueryApplicationService userQueryApplicationService;

    @MockitoBean
    private BusinessMetricsService businessMetricsService;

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
    void usersWithoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/internal/agent-tools/system/users"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * 缺少权限时返回 403。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void usersWithoutPermissionReturns403() throws Exception {
        mockMvc.perform(get("/internal/agent-tools/system/users")
                        .with(authentication(auth("other:list"))))
                .andExpect(status().isForbidden());
    }

    /**
     * 具备权限时返回分页结果。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void usersReturnsPage() throws Exception {
        when(userQueryApplicationService.page(anyInt(), anyInt(), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(), 0L, 1, 10));

        mockMvc.perform(get("/internal/agent-tools/system/users")
                        .with(authentication(auth("user:list"))))
                .andExpect(status().isOk());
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
