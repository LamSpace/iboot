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

package com.iboot.system.contract;

import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenUtil;
import com.iboot.system.application.service.AuthApplicationService;
import com.iboot.system.application.service.BusinessMetricsService;
import com.iboot.system.application.service.LeaveQuotaApplicationService;
import com.iboot.system.application.service.tcc.LeaveQuotaTransferTccAction;
import com.iboot.system.common.util.MonitorUtils;
import com.iboot.system.domain.system.model.LeaveQuota;
import com.iboot.system.infrastructure.config.ApiVersionConfig;
import com.iboot.system.interfaces.controller.AuthController;
import com.iboot.system.interfaces.controller.InternalLeaveQuotaController;
import com.iboot.system.interfaces.controller.InternalLeaveQuotaTransferController;
import com.iboot.system.interfaces.dto.response.UserScopeResponse;
import io.restassured.module.mockmvc.RestAssuredMockMvc;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 系统服务契约验证基类。
 *
 * <p>由 Spring Cloud Contract 生成的提供者测试继承；只装配额度、权限范围与额度划转
 * 三个控制器，应用服务与 TCC 动作用 Mock 替代，因此验证的是路径、请求头、状态码与
 * 响应结构，不需要数据库、注册中心或消息队列。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = {InternalLeaveQuotaController.class, AuthController.class,
        InternalLeaveQuotaTransferController.class})
@Import({ApiVersionConfig.class, MonitorUtils.class, SystemContractBase.SecurityTestConfig.class})
@TestPropertySource(properties = {
        "iboot.leave-quota.internal-token=test-internal-token",
        "seata.enabled=true"
})
public abstract class SystemContractBase {

    /**
     * 额度应用服务。
     */
    @MockitoBean
    protected LeaveQuotaApplicationService leaveQuotaApplicationService;

    /**
     * 权限范围应用服务。
     */
    @MockitoBean
    protected AuthApplicationService authApplicationService;

    /**
     * 额度划转 TCC 动作。
     */
    @MockitoBean
    protected LeaveQuotaTransferTccAction leaveQuotaTransferTccAction;

    /**
     * 业务指标服务。
     */
    @MockitoBean
    protected BusinessMetricsService businessMetricsService;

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
     * 为契约请求准备固定的应用服务返回值，并把 MockMvc 交给 RestAssured。
     */
    @BeforeEach
    protected void stubApplicationServices() {
        RestAssuredMockMvc.mockMvc(mockMvc);
        when(leaveQuotaApplicationService.deduct(anyString(), anyLong(), anyInt()))
                .thenReturn(new LeaveQuota(1L, 2026, 10, 1, 0));
        when(leaveQuotaApplicationService.view(anyLong(), anyInt()))
                .thenReturn(new LeaveQuota(1L, 2026, 10, 1, 0));
        when(authApplicationService.getCurrentUserScope())
                .thenReturn(new UserScopeResponse(101L, "rag_dept", false, 4, 2L,
                        List.of(2L, 3L), List.of(2L, 3L, 4L),
                        List.of("ai:kb:query"), List.of("ROLE_RAG_DEPT")));
        when(leaveQuotaTransferTccAction.tryTransfer(anyString(), anyLong(), anyLong(), anyInt(), anyInt()))
                .thenReturn(true);
    }

    /**
     * 测试用安全配置。
     */
    @TestConfiguration
    @EnableWebSecurity
    @EnableMethodSecurity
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
         * 提供 Jackson 2 的 ObjectMapper，供 JWT 过滤器使用。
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
                    .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
            return http.build();
        }
    }
}
