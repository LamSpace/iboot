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

package com.iboot.ai.contract;

import com.iboot.ai.application.service.agent.AgentTriggerApplicationService;
import com.iboot.ai.application.service.agent.AgentTriggerResult;
import com.iboot.ai.domain.agent.AgentTriggerStatus;
import com.iboot.ai.interfaces.advisor.AiExceptionHandler;
import com.iboot.ai.interfaces.controller.InternalAgentTriggerController;
import com.iboot.kernel.security.Constants;
import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenUtil;
import io.restassured.module.mockmvc.RestAssuredMockMvc;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 声明式触发提供者契约基类。
 *
 * <p>只装配 {@link InternalAgentTriggerController}，应用服务用 Mock 替代；验证路径、请求头、
 * 状态码与响应结构，不需要数据库、注册中心或模型。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = InternalAgentTriggerController.class,
        properties = {"iboot.ai.agent.enabled=true", "iboot.ai.agent.triggers.enabled=true"})
@Import({AiExceptionHandler.class, AgentTriggerContractBase.SecurityTestConfig.class})
public abstract class AgentTriggerContractBase {

    /**
     * 触发应用服务。
     */
    @MockitoBean
    protected AgentTriggerApplicationService triggerService;

    /**
     * JWT 工具。
     */
    @MockitoBean
    protected JwtTokenUtil jwtTokenUtil;

    /**
     * JWT 安全配置。
     */
    @MockitoBean
    protected JwtSecurityConfig jwtSecurityConfig;

    /**
     * 共享 Redis 模板。
     */
    @MockitoBean
    protected RedisTemplate<String, Object> redisTemplate;

    /**
     * 契约测试使用的 MockMvc。
     */
    @Autowired
    protected MockMvc mockMvc;

    /**
     * 准备当前调用方与固定的触发结果。
     */
    @BeforeEach
    protected void setUp() {
        RestAssuredMockMvc.mockMvc(mockMvc);
        Map<String, Object> principal = Map.of("userId", 7L, "username", "alice",
                Constants.ACT, Map.of("sub", "iboot-workflow"));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ai:agent:use"))));
        when(triggerService.trigger(any(), any(), any()))
                .thenReturn(new AgentTriggerResult(10L, 20L, AgentTriggerStatus.RECEIVED, false));
    }

    /**
     * 清理安全上下文。
     */
    @AfterEach
    protected void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    /**
     * 测试用安全配置。
     */
    @TestConfiguration
    @EnableWebSecurity
    static class SecurityTestConfig {

        /**
         * 允许所有请求进入控制器；授权由控制器测试覆盖。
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

        /**
         * 契约请求没有经过 JWT 过滤器，用拦截器补上调用者上下文。
         *
         * @return MVC 配置
         */
        @Bean
        WebMvcConfigurer agentTriggerAuthConfigurer() {
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    registry.addInterceptor(new HandlerInterceptor() {
                        @Override
                        public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                                                 Object handler) {
                            Map<String, Object> principal;
                            if ("Bearer service-token".equals(request.getHeader("Authorization"))) {
                                principal = Map.of("userId", 0L, "username", "iboot-job",
                                        Constants.PRINCIPAL_TYPE, Constants.PRINCIPAL_TYPE_SERVICE,
                                        Constants.CLIENT_ID, "iboot-job");
                            } else {
                                principal = Map.of("userId", 7L, "username", "alice",
                                        Constants.ACT, Map.of("sub", "iboot-workflow"));
                            }
                            SecurityContextHolder.getContext().setAuthentication(
                                    new UsernamePasswordAuthenticationToken(principal, null,
                                            List.of(new SimpleGrantedAuthority("ai:agent:use"))));
                            return true;
                        }

                        @Override
                        public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                                    Object handler, Exception ex) {
                            SecurityContextHolder.clearContext();
                        }
                    });
                }
            };
        }
    }
}
