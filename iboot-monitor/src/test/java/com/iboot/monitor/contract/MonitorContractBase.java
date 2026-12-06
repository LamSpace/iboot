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

package com.iboot.monitor.contract;

import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenUtil;
import com.iboot.kernel.web.PageResult;
import com.iboot.monitor.application.service.LoginLogApplicationService;
import com.iboot.monitor.application.service.LoginLogQueryApplicationService;
import com.iboot.monitor.application.service.OperateLogApplicationService;
import com.iboot.monitor.application.service.RunLogApplicationService;
import com.iboot.monitor.domain.monitor.model.LoginLog;
import com.iboot.monitor.infrastructure.config.ApiVersionConfig;
import com.iboot.monitor.interfaces.controller.InternalAgentToolLogController;
import com.iboot.monitor.interfaces.controller.LogController;
import com.iboot.monitor.interfaces.dto.response.LoginLogResponse;
import io.restassured.module.mockmvc.RestAssuredMockMvc;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

/**
 * 监控服务契约验证基类。
 *
 * <p>由 Spring Cloud Contract 生成的提供者测试继承；只装配 {@link LogController}，
 * 登录日志应用服务用 Mock 替代，因此验证的是路径、请求头、状态码与响应结构，不需要
 * 数据库、注册中心或消息队列。契约测试不启用方法级授权，授权由控制器测试覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = {LogController.class, InternalAgentToolLogController.class})
@Import({ApiVersionConfig.class, MonitorContractBase.SecurityTestConfig.class})
public abstract class MonitorContractBase {

    /**
     * 登录日志应用服务。
     */
    @MockitoBean
    protected LoginLogApplicationService loginLogApplicationService;

    /**
     * 登录日志查询服务，供智能体内部工具端点使用。
     */
    @MockitoBean
    protected LoginLogQueryApplicationService loginLogQueryApplicationService;

    /**
     * 操作日志应用服务。
     */
    @MockitoBean
    protected OperateLogApplicationService operateLogApplicationService;

    /**
     * 运行日志应用服务。
     */
    @MockitoBean
    protected RunLogApplicationService runLogApplicationService;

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
     * 为契约请求准备固定的登录日志返回值，并把 MockMvc 交给 RestAssured。
     */
    @BeforeEach
    protected void stubApplicationServices() {
        RestAssuredMockMvc.mockMvc(mockMvc);
        when(loginLogApplicationService.getLoginLogPage(anyInt(), anyInt()))
                .thenReturn(List.of(loginLog()));
        when(loginLogApplicationService.countLoginLogs()).thenReturn(1L);
        when(loginLogQueryApplicationService.page(anyInt(), anyInt(), any(), any(), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(LoginLogResponse.from(loginLog())), 1L, 1, 10));
    }

    private LoginLog loginLog() {
        LoginLog log = new LoginLog();
        log.setId(1L);
        log.setUsername("admin");
        log.setIpAddress("127.0.0.1");
        log.setStatus(1);
        log.setMessage("登录成功");
        log.setLoginTime(LocalDateTime.of(2026, 11, 1, 10, 0, 0));
        return log;
    }

    /**
     * 测试用安全配置。
     */
    @TestConfiguration
    @EnableWebSecurity
    static class SecurityTestConfig {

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
