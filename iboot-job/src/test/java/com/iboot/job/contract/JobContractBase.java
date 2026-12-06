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

package com.iboot.job.contract;

import com.iboot.job.application.service.JobApplicationService;
import com.iboot.job.application.service.JobQueryApplicationService;
import com.iboot.job.application.service.backup.BackupApplicationService;
import com.iboot.job.application.service.backup.BackupSummary;
import com.iboot.job.application.service.backup.RestoreDrillService;
import com.iboot.job.domain.backup.model.BackupRecord;
import com.iboot.job.domain.backup.model.BackupTriggerType;
import com.iboot.job.infrastructure.config.ApiVersionConfig;
import com.iboot.job.interfaces.controller.BackupController;
import com.iboot.job.interfaces.controller.InternalAgentToolJobController;
import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenUtil;
import io.restassured.module.mockmvc.RestAssuredMockMvc;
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
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 调度服务契约验证基类。
 *
 * <p>由 Spring Cloud Contract 生成的提供者测试继承；只装配 {@link BackupController}，
 * 备份与恢复演练应用服务用 Mock 替代，因此验证的是路径、请求头、状态码与响应结构，
 * 不需要数据库、注册中心或消息队列。契约测试不启用方法级授权，授权由控制器测试覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = {BackupController.class, InternalAgentToolJobController.class})
@Import({ApiVersionConfig.class, JobContractBase.SecurityTestConfig.class})
public abstract class JobContractBase {

    /**
     * 备份应用服务。
     */
    @MockitoBean
    protected BackupApplicationService backupApplicationService;

    /**
     * 恢复演练服务。
     */
    @MockitoBean
    protected RestoreDrillService restoreDrillService;

    /**
     * 定时任务应用服务，供智能体内部工具端点使用。
     */
    @MockitoBean
    protected JobApplicationService jobApplicationService;

    /**
     * 定时任务查询服务，供智能体内部工具端点使用。
     */
    @MockitoBean
    protected JobQueryApplicationService jobQueryApplicationService;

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
     * 准备固定的备份返回值与当前操作人，并把 MockMvc 交给 RestAssured。
     */
    @BeforeEach
    protected void stubApplicationServices() {
        RestAssuredMockMvc.mockMvc(mockMvc);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin", "n/a", List.of()));
        when(backupApplicationService.summary()).thenReturn(new BackupSummary(true, 1L, 1024L,
                LocalDateTime.of(2026, 11, 1, 10, 0)));
        when(backupApplicationService.triggerManual(anyString())).thenReturn(BackupRecord.start(
                "B20261101-1", BackupTriggerType.MANUAL, "iboot", "admin",
                LocalDateTime.of(2026, 11, 1, 10, 0)));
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
