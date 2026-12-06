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

import com.iboot.ai.application.service.agent.AgentRunConflictException;
import com.iboot.ai.application.service.agent.AgentRunExpiredException;
import com.iboot.ai.application.service.agentgraph.AgentGraphNotFoundException;
import com.iboot.ai.application.service.agentgraph.AgentGraphRunService;
import com.iboot.ai.interfaces.advisor.AiExceptionHandler;
import com.iboot.ai.interfaces.dto.AgentGraphRunView;
import com.iboot.ai.interfaces.dto.AgentGraphSummary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 图编排接口测试。
 *
 * <p>用 standalone MockMvc 验证启动/查询/确认的状态码、异常映射与参数校验；
 * 另用反射断言每个端点都要求 {@code ai:agent:use}。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentGraphControllerTest {

    private final AgentGraphRunService service = mock(AgentGraphRunService.class);

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new AgentGraphController(service))
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, "Bearer tk"))
                .setControllerAdvice(new AiExceptionHandler())
                .build();
        Map<String, Object> principal = Map.of("userId", 7L, "username", "tester");
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, "tk",
                List.of(new SimpleGrantedAuthority("ai:agent:use")));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listsGraphs() throws Exception {
        when(service.list()).thenReturn(List.of(new AgentGraphSummary("demo", "演示", 3)));

        mockMvc.perform(get("/api/ai/agent/graphs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("demo"))
                .andExpect(jsonPath("$[0].nodeCount").value(3));
    }

    @Test
    void startsGraphWithAcceptedStatus() throws Exception {
        when(service.start(any(), eq("demo"), eq("你好"))).thenReturn(view("RUNNING"));

        mockMvc.perform(post("/api/ai/agent/graphs/demo/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"input\":\"你好\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("RUNNING"));
        verify(service).start(any(), eq("demo"), eq("你好"));
    }

    @Test
    void startsGraphWithoutBody() throws Exception {
        when(service.start(any(), eq("demo"), eq(""))).thenReturn(view("RUNNING"));

        mockMvc.perform(post("/api/ai/agent/graphs/demo/runs"))
                .andExpect(status().isAccepted());
        verify(service).start(any(), eq("demo"), eq(""));
    }

    @Test
    void queriesRun() throws Exception {
        when(service.query(any(), eq(1L))).thenReturn(view("COMPLETED"));

        mockMvc.perform(get("/api/ai/agent/graphs/runs/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void confirmsRun() throws Exception {
        when(service.confirm(any(), eq(1L), eq(true))).thenReturn(view("EXECUTING"));

        mockMvc.perform(post("/api/ai/agent/graphs/runs/1/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXECUTING"));
    }

    @Test
    void unknownGraphReturnsNotFound() throws Exception {
        when(service.start(any(), eq("missing"), any()))
                .thenThrow(new AgentGraphNotFoundException("图不存在"));

        mockMvc.perform(post("/api/ai/agent/graphs/missing/runs"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("agent_graph_not_found"));
    }

    @Test
    void conflictReturnsConflict() throws Exception {
        when(service.confirm(any(), eq(1L), eq(true)))
                .thenThrow(new AgentRunConflictException("运行已被处理"));

        mockMvc.perform(post("/api/ai/agent/graphs/runs/1/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true}"))
                .andExpect(status().isConflict());
    }

    @Test
    void expiredReturnsGone() throws Exception {
        when(service.confirm(any(), eq(1L), eq(true)))
                .thenThrow(new AgentRunExpiredException());

        mockMvc.perform(post("/api/ai/agent/graphs/runs/1/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true}"))
                .andExpect(status().isGone());
    }

    @Test
    void oversizedInputReturnsBadRequest() throws Exception {
        String input = "x".repeat(8_001);

        mockMvc.perform(post("/api/ai/agent/graphs/demo/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"input\":\"" + input + "\"}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).start(any(), any(), any());
    }

    @Test
    void endpointsRequireAgentUsePermission() {
        Set<String> names = Set.of("list", "start", "query", "confirm");
        for (Method method : AgentGraphController.class.getDeclaredMethods()) {
            if (!names.contains(method.getName())) {
                continue;
            }
            PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
            assertThat(annotation).isNotNull();
            assertThat(annotation.value()).isEqualTo("hasAuthority('ai:agent:use')");
        }
    }

    private AgentGraphRunView view(String status) {
        return new AgentGraphRunView(1L, "demo", status, "read", List.of(), null, null, null,
                null, null);
    }
}
