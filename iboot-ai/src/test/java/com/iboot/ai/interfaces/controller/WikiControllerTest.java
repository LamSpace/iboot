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

import com.iboot.ai.application.service.wiki.WikiException;
import com.iboot.ai.application.service.wiki.WikiReviewService;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import com.iboot.ai.infrastructure.security.PermissionScope;
import com.iboot.ai.infrastructure.security.PermissionScopeClient;
import com.iboot.ai.interfaces.advisor.AiExceptionHandler;
import com.iboot.ai.interfaces.dto.WikiCompileJobResponse;
import com.iboot.ai.interfaces.dto.WikiPageDetailResponse;
import com.iboot.ai.interfaces.dto.WikiPageSummaryResponse;
import com.iboot.kernel.security.JwtTokenUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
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

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@link WikiController} 的接口测试。
 *
 * <p>覆盖审阅查询、发布、回滚、重编译权限控制、参数校验与异常状态映射。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = WikiController.class, properties = "iboot.ai.wiki.enabled=true")
@Import({AiExceptionHandler.class, WikiControllerTest.SecurityTestConfig.class})
class WikiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WikiReviewService service;

    @MockitoBean
    private PermissionScopeClient permissionScopeClient;

    @MockitoBean
    private JwtTokenUtil jwtTokenUtil;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 查询页面需要 ai:wiki:query，并返回页面列表与详情。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void queryRequiresWikiQueryPermission() throws Exception {
        mockMvc.perform(get("/api/ai/wiki/pages").with(authentication(auth("ai:kb:query"))))
                .andExpect(status().isForbidden());

        PermissionScope scope = scope();
        when(permissionScopeClient.fetchCurrentUserScope()).thenReturn(scope);
        WikiPageSummaryResponse summary = new WikiPageSummaryResponse(1L, 2L, "travel", "差旅标准", "DRAFT",
                1, null, null, null, LocalDateTime.now());
        when(service.listPages(scope, 2L, WikiPageStatus.DRAFT)).thenReturn(List.of(summary));
        when(service.getPage(scope, 1L)).thenReturn(new WikiPageDetailResponse(summary, null, null,
                List.of(), List.of(), List.of(), List.of()));

        mockMvc.perform(get("/api/ai/wiki/pages?kbId=2&status=DRAFT").with(authentication(auth("ai:wiki:query"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].slug").value("travel"));
        mockMvc.perform(get("/api/ai/wiki/pages/1").with(authentication(auth("ai:wiki:query"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.slug").value("travel"));
    }

    /**
     * 发布与回滚需要 ai:wiki:manage 且传递操作人；回滚缺少版本号返回 400。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void publishAndRollbackRequireManagePermission() throws Exception {
        PermissionScope scope = scope();
        when(permissionScopeClient.fetchCurrentUserScope()).thenReturn(scope);
        WikiPageSummaryResponse summary = new WikiPageSummaryResponse(1L, 2L, "travel", "差旅标准", "PUBLISHED",
                2, 2, 1L, LocalDateTime.now(), LocalDateTime.now());
        when(service.publish(scope, 1L, null, 1L)).thenReturn(summary);
        when(service.rollback(scope, 1L, 1, 1L)).thenReturn(summary);

        mockMvc.perform(post("/api/ai/wiki/pages/1/publish").with(authentication(auth("ai:wiki:query"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/ai/wiki/pages/1/publish")
                        .with(authentication(auth("ai:wiki:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
        verify(service).publish(scope, 1L, null, 1L);

        mockMvc.perform(post("/api/ai/wiki/pages/1/rollback")
                        .with(authentication(auth("ai:wiki:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/ai/wiki/pages/1/rollback")
                        .with(authentication(auth("ai:wiki:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revisionNo\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latestRevisionNo").value(2));
        verify(service).rollback(scope, 1L, 1, 1L);
    }

    /**
     * 重编译与任务列表接口权限和异常映射。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void recompileListsJobsAndMapsWikiException() throws Exception {
        PermissionScope scope = scope();
        when(permissionScopeClient.fetchCurrentUserScope()).thenReturn(scope);
        WikiCompileJobResponse job = new WikiCompileJobResponse(9L, 2L, 5L, "MANUAL", "PENDING", 0, null,
                null, null, 0, 0, LocalDateTime.now(), null);
        when(service.recompileDocument(scope, 5L, 1L)).thenReturn(job);
        when(service.listCompileJobs(scope, 2L, null)).thenReturn(List.of(job));

        mockMvc.perform(post("/api/ai/wiki/documents/5/recompile")
                        .with(authentication(auth("ai:wiki:query"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/ai/wiki/documents/5/recompile")
                        .with(authentication(auth("ai:wiki:manage"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(9));
        mockMvc.perform(get("/api/ai/wiki/compile-jobs?kbId=2").with(authentication(auth("ai:wiki:query"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].triggerType").value("MANUAL"));

        when(service.getPage(scope, 99L)).thenThrow(new WikiException(HttpStatus.NOT_FOUND,
                "wiki_page_not_found", "Wiki 页面不存在"));
        mockMvc.perform(get("/api/ai/wiki/pages/99").with(authentication(auth("ai:wiki:query"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("wiki_page_not_found"));
    }

    private PermissionScope scope() {
        return new PermissionScope(1L, "tester", false, 5, 2L, List.of(), List.of(2L),
                List.of("ai:wiki:query", "ai:wiki:manage"), List.of());
    }

    private Authentication auth(String... authorities) {
        return new UsernamePasswordAuthenticationToken(
                Map.of("userId", 1L, "username", "tester"), null,
                java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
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
