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

package com.iboot.workflow.interfaces.controller;

import com.iboot.kernel.security.JwtSecurityConfig;
import com.iboot.kernel.security.JwtTokenUtil;
import com.iboot.kernel.logging.Log;
import com.iboot.kernel.web.BusinessException;
import com.iboot.kernel.web.PageResult;
import com.iboot.workflow.application.service.ApprovalApplicationService;
import com.iboot.workflow.application.service.ApprovalDetail;
import com.iboot.workflow.application.service.ApprovalItem;
import com.iboot.workflow.domain.workflow.model.LeaveApplication;
import com.iboot.workflow.domain.workflow.model.LeaveStatus;
import com.iboot.workflow.domain.workflow.model.WorkflowTask;
import com.iboot.workflow.infrastructure.agent.AgentTriggerClient;
import com.iboot.workflow.infrastructure.config.ApiVersionConfig;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 智能体审批工具内部接口测试。
 *
 * <p>验证登录态、{@code approval:approve} 权限、驳回意见校验与视图映射；
 * 安全上下文的 principal 使用 JWT 过滤器约定的 Map 结构。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = InternalAgentToolApprovalController.class)
@Import({ApiVersionConfig.class, com.iboot.kernel.web.GlobalExceptionHandler.class,
        InternalAgentToolApprovalControllerTest.SecurityTestConfig.class})
class InternalAgentToolApprovalControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApprovalApplicationService approvalApplicationService;

    @MockitoBean
    private AgentTriggerClient agentTriggerClient;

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
    void todoWithoutAuthenticationReturns401() throws Exception {
        mockMvc.perform(get("/internal/agent-tools/approval/todo"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * 缺少审批权限时返回 403。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void todoWithoutPermissionReturns403() throws Exception {
        mockMvc.perform(get("/internal/agent-tools/approval/todo")
                        .with(authentication(auth("other:approve"))))
                .andExpect(status().isForbidden());
    }

    /**
     * 待办返回精简视图。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void todoReturnsPage() throws Exception {
        when(approvalApplicationService.findTodo(anyLong(), anyInt(), anyInt()))
                .thenReturn(new PageResult<>(List.of(item()), 1L, 1, 10));

        mockMvc.perform(get("/internal/agent-tools/approval/todo")
                        .with(authentication(auth("approval:approve"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.data[0].id").value(10))
                .andExpect(jsonPath("$.data.data[0].status").value("PENDING"));
    }

    /**
     * 详情返回申请与历史。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void detailReturnsView() throws Exception {
        when(approvalApplicationService.detail(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(detail());

        mockMvc.perform(get("/internal/agent-tools/approval/10")
                        .with(authentication(auth("approval:approve"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.application.id").value(10))
                .andExpect(jsonPath("$.data.application.applicantName").value("张三"));
    }

    /**
     * 驳回意见为空时返回 400。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void rejectWithoutCommentReturns400() throws Exception {
        doThrow(new BusinessException(400, "驳回原因不能为空"))
                .when(approvalApplicationService).reject(anyLong(), anyLong(), any(), any());

        mockMvc.perform(post("/internal/agent-tools/approval/10/reject")
                        .with(authentication(auth("approval:approve")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }

    /**
     * 通过操作调用应用服务。
     *
     * @throws Exception MockMvc 调用失败时抛出
     */
    @Test
    void approveInvokesService() throws Exception {
        mockMvc.perform(post("/internal/agent-tools/approval/10/approve")
                        .with(authentication(auth("approval:approve")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"同意\"}"))
                .andExpect(status().isOk());

        verify(approvalApplicationService).approve(10L, 1L, "alice", "同意");
        verifyNoInteractions(agentTriggerClient);
    }

    /**
     * 写端点带智能体工具审计标题。
     *
     * @throws Exception 反射读取方法失败时抛出
     */
    @Test
    void writeEndpointsAreAudited() throws Exception {
        Log approve = InternalAgentToolApprovalController.class
                .getMethod("approve", Long.class, com.iboot.workflow.interfaces.dto.request.ApprovalDecisionRequest.class)
                .getAnnotation(Log.class);
        Log reject = InternalAgentToolApprovalController.class
                .getMethod("reject", Long.class, com.iboot.workflow.interfaces.dto.request.ApprovalDecisionRequest.class)
                .getAnnotation(Log.class);

        assertThat(approve).isNotNull();
        assertThat(approve.title()).startsWith("智能体工具-");
        assertThat(reject).isNotNull();
        assertThat(reject.title()).startsWith("智能体工具-");
    }

    private static Authentication auth(final String... authorities) {
        Map<String, Object> principal = Map.of("userId", 1L, "username", "alice");
        return new UsernamePasswordAuthenticationToken(principal, null,
                List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList());
    }

    private ApprovalItem item() {
        ApprovalItem item = new ApprovalItem();
        item.setApplication(application());
        item.setTask(task());
        item.setApplicantName("张三");
        item.setApproverName("李四");
        return item;
    }

    private ApprovalDetail detail() {
        ApprovalDetail detail = new ApprovalDetail();
        detail.setApplication(application());
        detail.setHistory(List.of());
        detail.setApplicantName("张三");
        detail.setApproverName("李四");
        return detail;
    }

    private LeaveApplication application() {
        LeaveApplication application = new LeaveApplication();
        application.setId(10L);
        application.setApplicantId(1L);
        application.setApproverId(2L);
        application.setLeaveType("ANNUAL");
        application.setStartTime(LocalDateTime.of(2026, 11, 2, 9, 0));
        application.setEndTime(LocalDateTime.of(2026, 11, 3, 18, 0));
        application.setReason("回家");
        application.setStatus(LeaveStatus.PENDING);
        application.setCreateTime(LocalDateTime.now());
        return application;
    }

    private WorkflowTask task() {
        WorkflowTask task = new WorkflowTask();
        task.setTaskId("task-1");
        task.setProcessInstanceId("pid-10");
        task.setAssigneeId(2L);
        task.setTaskName("审批");
        task.setCreateTime(LocalDateTime.now());
        return task;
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
