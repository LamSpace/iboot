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

package com.iboot.auth.contract;

import com.iboot.auth.application.service.AuthApplicationService;
import com.iboot.auth.application.service.PersonalAccessTokenService;
import com.iboot.auth.domain.model.PersonalAccessTokenCreated;
import com.iboot.auth.domain.model.PersonalAccessTokenSummary;
import com.iboot.auth.infrastructure.config.ApiVersionConfig;
import com.iboot.auth.infrastructure.security.AuthorizationServerConfig;
import com.iboot.auth.interfaces.controller.AuthController;
import com.iboot.auth.interfaces.controller.PersonalAccessTokenController;
import com.iboot.kernel.security.Constants;
import com.iboot.kernel.security.KernelSecurityAutoConfiguration;
import io.restassured.module.mockmvc.RestAssuredMockMvc;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.when;

/**
 * 认证服务契约验证基类。
 *
 * <p>由 Spring Cloud Contract 生成的提供者测试继承；只装配 {@link AuthController} 与
 * {@link PersonalAccessTokenController}，应用服务用 Mock 替代，并排除授权服务器与内核安全
 * 自动配置，因此不需要数据库、Redis 或 OAuth2 端点即可验证路径、版本头与响应结构。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = {AuthController.class, PersonalAccessTokenController.class},
        excludeAutoConfiguration = KernelSecurityAutoConfiguration.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = AuthorizationServerConfig.class))
@Import({ApiVersionConfig.class, AuthContractBase.SecurityTestConfig.class})
public abstract class AuthContractBase {

    /**
     * 认证应用服务。
     */
    @MockitoBean
    protected AuthApplicationService authApplicationService;

    /**
     * 个人访问令牌应用服务。
     */
    @MockitoBean
    protected PersonalAccessTokenService personalAccessTokenService;

    /**
     * 契约测试使用的 MockMvc。
     */
    @Autowired
    protected MockMvc mockMvc;

    /**
     * 把 MockMvc 交给 RestAssured，并为 PAT 契约返回固定数据。
     */
    @BeforeEach
    protected void setUpMockMvc() {
        RestAssuredMockMvc.mockMvc(mockMvc);
        when(personalAccessTokenService.create(7L, "ci", 30L, List.of("user:list")))
                .thenReturn(new PersonalAccessTokenCreated(42L, "ci", List.of("user:list"),
                        "jwt-token", LocalDateTime.of(2026, 11, 1, 10, 0),
                        LocalDateTime.of(2026, 12, 1, 10, 0)));
        when(personalAccessTokenService.list(7L)).thenReturn(List.of(
                new PersonalAccessTokenSummary(1L, "ci", List.of("user:list"),
                        PersonalAccessTokenService.STATUS_ACTIVE,
                        LocalDateTime.of(2026, 11, 1, 10, 0),
                        LocalDateTime.of(2026, 12, 1, 10, 0), null)));
    }

    /**
     * 清理安全上下文。
     */
    @AfterEach
    protected void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    /**
     * 测试用 Web 与安全配置。
     */
    @TestConfiguration
    @EnableWebSecurity
    static class SecurityTestConfig {

        /**
         * 提供内存指标注册表，避免监控过滤器在测试中空指针。
         *
         * @return 指标注册表
         */
        @Bean
        io.micrometer.core.instrument.MeterRegistry meterRegistry() {
            return new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        }

        /**
         * 提供 Jackson 2 的 ObjectMapper。
         *
         * @return Jackson 2 ObjectMapper
         */
        @Bean
        com.fasterxml.jackson.databind.ObjectMapper jackson2ObjectMapper() {
            return new com.fasterxml.jackson.databind.ObjectMapper();
        }

        /**
         * 允许所有请求进入控制器。
         *
         * @param http 安全配置
         * @return 过滤链
         * @throws Exception 配置失败时抛出
         */
        @Bean
        SecurityFilterChain securityFilterChain(final HttpSecurity http) throws Exception {
            http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
                    .addFilterBefore(interactiveSessionFilter(), AnonymousAuthenticationFilter.class);
            return http.build();
        }

        /**
         * 为每个契约请求注入交互式会话主体，供控制器读取用户 ID。
         *
         * @return 会话过滤链
         */
        private OncePerRequestFilter interactiveSessionFilter() {
            return new OncePerRequestFilter() {
                @Override
                protected void doFilterInternal(final HttpServletRequest request,
                                                final HttpServletResponse response,
                                                final FilterChain filterChain)
                        throws ServletException, IOException {
                    Map<String, Object> principal = Map.of(
                            Constants.USER_ID, 7L,
                            "username", "tester",
                            Constants.PAT_CLAIM, false);
                    SecurityContextHolder.getContext().setAuthentication(
                            new UsernamePasswordAuthenticationToken(principal, null, List.of()));
                    try {
                        filterChain.doFilter(request, response);
                    } finally {
                        SecurityContextHolder.clearContext();
                    }
                }
            };
        }
    }
}
