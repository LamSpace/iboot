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

import com.iboot.ai.application.service.skill.SkillApplicationService;
import com.iboot.ai.application.service.skill.SkillConflictException;
import com.iboot.ai.application.service.skill.SkillSelfReviewException;
import com.iboot.ai.domain.skill.SkillDefinition;
import com.iboot.ai.domain.skill.SkillStatus;
import com.iboot.ai.domain.skill.SkillVisibility;
import com.iboot.ai.interfaces.advisor.AiExceptionHandler;
import com.iboot.kernel.security.JwtTokenUtil;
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

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@link SkillController} 的接口测试。
 *
 * <p>覆盖权限码、自审拒绝、审核成功与非法状态转换的状态码映射。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = SkillController.class, properties = "iboot.ai.agent.enabled=true")
@Import({AiExceptionHandler.class, SkillControllerTest.SecurityTestConfig.class})
class SkillControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SkillApplicationService service;

    @MockitoBean
    private JwtTokenUtil jwtTokenUtil;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 查询可用技能需要 ai:skill:use。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void availableRequiresUsePermission() throws Exception {
        mockMvc.perform(get("/api/ai/skills/available").with(authentication(auth("ai:chat"))))
                .andExpect(status().isForbidden());

        when(service.available(1L)).thenReturn(List.of(definition(SkillStatus.PUBLISHED)));
        mockMvc.perform(get("/api/ai/skills/available").with(authentication(auth("ai:skill:use"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].skillId").value("global.10"));
    }

    /**
     * 缺少 ai:skill:review 时审核接口返回 403。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void reviewRequiresReviewPermission() throws Exception {
        mockMvc.perform(post("/api/ai/skills/10/review")
                        .with(authentication(auth("ai:skill:use")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true}"))
                .andExpect(status().isForbidden());
    }

    /**
     * 自审拒绝映射为 403 与稳定错误码。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void selfReviewMapsToForbidden() throws Exception {
        when(service.review(eq(10L), eq(1L), anyBoolean(), any()))
                .thenThrow(new SkillSelfReviewException("不能审核自己提交的技能"));

        mockMvc.perform(post("/api/ai/skills/10/review")
                        .with(authentication(auth("ai:skill:review")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("skill_self_review_forbidden"));
    }

    /**
     * 第二账号审核通过返回 APPROVED。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void secondAccountReviewSucceeds() throws Exception {
        when(service.review(eq(10L), eq(2L), eq(true), anyString()))
                .thenReturn(definition(SkillStatus.APPROVED));

        mockMvc.perform(post("/api/ai/skills/10/review")
                        .with(authentication(auth("ai:skill:review", "userId", 2L)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true,\"comment\":\"ok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
    }

    /**
     * 非法状态转换映射为 409。
     *
     * @throws Exception MockMvc 执行失败时抛出
     */
    @Test
    void illegalTransitionMapsToConflict() throws Exception {
        when(service.publish(10L, 1L)).thenThrow(new SkillConflictException("当前状态不能发布"));

        mockMvc.perform(post("/api/ai/skills/10/publish")
                        .with(authentication(auth("ai:skill:publish"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("skill_conflict"));
    }

    private SkillDefinition definition(SkillStatus status) {
        return new SkillDefinition("global.10", 10L, "ops", "运维技能", "content", SkillVisibility.GLOBAL,
                1L, status, null, null, null, null, null, null, null, null, null);
    }

    private Authentication auth(String authority) {
        return auth(authority, "userId", 1L);
    }

    private Authentication auth(String authority, String key, Object value) {
        return new UsernamePasswordAuthenticationToken(
                Map.of("userId", value, "username", "tester"), null,
                List.of(new SimpleGrantedAuthority(authority)));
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
