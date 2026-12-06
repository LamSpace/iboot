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
import com.iboot.system.application.mapper.system.UserMapper;
import com.iboot.system.application.service.AuthApplicationService;
import com.iboot.system.application.service.BusinessMetricsService;
import com.iboot.system.application.service.ConfigApplicationService;
import com.iboot.system.application.service.DeptApplicationService;
import com.iboot.system.application.service.LeaveQuotaApplicationService;
import com.iboot.system.application.service.MenuApplicationService;
import com.iboot.system.application.service.PostApplicationService;
import com.iboot.system.application.service.RoleApplicationService;
import com.iboot.system.application.service.UserApplicationService;
import com.iboot.system.application.service.UserQueryApplicationService;
import com.iboot.system.application.service.tcc.LeaveQuotaTransferTccAction;
import com.iboot.system.common.util.MonitorUtils;
import com.iboot.system.domain.system.model.Dept;
import com.iboot.system.domain.system.model.LeaveQuota;
import com.iboot.system.domain.system.model.Menu;
import com.iboot.system.domain.system.model.Role;
import com.iboot.system.domain.system.model.User;
import com.iboot.system.infrastructure.config.ApiVersionConfig;
import com.iboot.system.interfaces.controller.AuthController;
import com.iboot.system.interfaces.controller.DeptController;
import com.iboot.system.interfaces.controller.InternalLeaveQuotaController;
import com.iboot.system.interfaces.controller.InternalAgentToolUserController;
import com.iboot.system.interfaces.controller.InternalLeaveQuotaTransferController;
import com.iboot.system.interfaces.controller.MenuController;
import com.iboot.system.interfaces.controller.RoleController;
import com.iboot.system.interfaces.controller.UserController;
import com.iboot.system.interfaces.dto.response.UserResponse;
import com.iboot.system.interfaces.dto.response.UserScopeResponse;
import com.iboot.kernel.web.PageResult;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 系统服务契约验证基类。
 *
 * <p>由 Spring Cloud Contract 生成的提供者测试继承；只装配额度、权限范围、额度划转以及
 * 用户/部门/菜单/角色管理控制器，应用服务与 TCC 动作用 Mock 替代，因此验证的是路径、
 * 请求头、状态码与响应结构，不需要数据库、注册中心或消息队列。
 *
 * <p>契约测试只验证请求与响应形状，不启用方法级授权；授权行为由控制器测试与
 * {@code api-contract-regression} 的权限矩阵覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = {InternalLeaveQuotaController.class, AuthController.class,
        InternalLeaveQuotaTransferController.class, UserController.class, DeptController.class,
        MenuController.class, RoleController.class, InternalAgentToolUserController.class})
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
     * 用户映射器。
     */
    @MockitoBean
    protected UserMapper userMapper;

    /**
     * 用户应用服务。
     */
    @MockitoBean
    protected UserApplicationService userApplicationService;

    /**
     * 用户列表查询服务，供智能体内部工具端点使用。
     */
    @MockitoBean
    protected UserQueryApplicationService userQueryApplicationService;

    /**
     * 配置应用服务。
     */
    @MockitoBean
    protected ConfigApplicationService configApplicationService;

    /**
     * 部门应用服务。
     */
    @MockitoBean
    protected DeptApplicationService deptApplicationService;

    /**
     * 岗位应用服务。
     */
    @MockitoBean
    protected PostApplicationService postApplicationService;

    /**
     * 角色应用服务。
     */
    @MockitoBean
    protected RoleApplicationService roleApplicationService;

    /**
     * 菜单应用服务。
     */
    @MockitoBean
    protected MenuApplicationService menuApplicationService;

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

        User user = User.builder().id(10L).username("alice").nickname("爱丽丝")
                .deptId(2L).status(1).roleIds(List.of(5L)).build();
        when(userApplicationService.getUserPage(1, 200)).thenReturn(List.of(user));
        when(userApplicationService.countUsers()).thenReturn(1L);
        when(userMapper.toResponseList(anyList())).thenReturn(List.of(
                UserResponse.builder().id(10L).username("alice").nickname("爱丽丝")
                        .deptId(2L).status(1).roleIds(List.of(5L)).build()));
        when(userQueryApplicationService.page(anyInt(), anyInt(), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(UserResponse.builder().id(10L).username("alice")
                        .nickname("爱丽丝").deptId(2L).status(1).roleIds(List.of(5L)).build()), 1L, 1, 200));

        when(deptApplicationService.getAllDepts()).thenReturn(List.of(
                Dept.builder().id(1L).deptCode("HQ").deptName("总经办").status(1).build(),
                Dept.builder().id(2L).parentId(1L).deptCode("RD").deptName("研发部").status(1).build()));

        when(menuApplicationService.getAllMenus()).thenReturn(List.of(
                Menu.builder().id(100L).menuName("用户管理").menuType("C")
                        .permission("user:list").status(1).build()));

        Role role = Role.builder().id(5L).roleCode("admin").roleName("管理员")
                .roleSort(1).dataScope(1).status(1).build();
        when(roleApplicationService.getRolePage(1, 200)).thenReturn(List.of(role));
        when(roleApplicationService.countRoles()).thenReturn(1L);
        when(roleApplicationService.getRoleById(5L)).thenReturn(role);
        when(roleApplicationService.getRoleMenuIds(5L)).thenReturn(List.of(100L));
        when(roleApplicationService.getRoleDeptIds(5L)).thenReturn(List.of(2L));
    }

    /**
     * 测试用安全配置。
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
