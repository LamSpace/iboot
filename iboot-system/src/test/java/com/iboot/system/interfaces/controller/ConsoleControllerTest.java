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

package com.iboot.system.interfaces.controller;

import com.iboot.kernel.web.GlobalExceptionHandler;
import com.iboot.system.application.service.BusinessMetricsService;
import com.iboot.system.application.service.console.ConsoleCredentialApplicationService;
import com.iboot.system.application.service.console.ConsoleDefinition;
import com.iboot.system.common.util.MonitorUtils;
import com.iboot.system.infrastructure.config.ApiVersionConfig;
import com.iboot.system.interfaces.dto.response.ConsoleCredentialResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 控制台控制器测试。
 *
 * <p>覆盖成功、无权限和未知控制台三种响应，并验证 hint 模式不泄露密码。普通响应经
 * CloudEvent 响应包装，业务字段位于 {@code data.data} 下；异常响应保持 {@code data}
 * 原样。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = ConsoleController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({ApiVersionConfig.class, GlobalExceptionHandler.class, MonitorUtils.class})
class ConsoleControllerTest {

    private static final String VERSION_HEADER = "Accept-Version";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ConsoleCredentialApplicationService credentialApplicationService;

    @MockitoBean
    private BusinessMetricsService businessMetricsService;

    /**
     * 验证有权限时返回凭据并禁止缓存。
     *
     * @throws Exception 请求执行失败时抛出
     */
    @Test
    void returnsCredentialsWithNoStore() throws Exception {
        when(credentialApplicationService.find("nacos")).thenReturn(Optional.of(ConsoleDefinition.NACOS));
        when(credentialApplicationService.getCredentials(ConsoleDefinition.NACOS)).thenReturn(
                ConsoleCredentialResponse.full("nacos", "nacos", null, "secret", "NACOS_ADMIN_PASSWORD"));

        mockMvc.perform(get("/api/system/consoles/nacos/credentials").header(VERSION_HEADER, "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.code").value(200))
                .andExpect(jsonPath("$.data.data.mode").value("full"))
                .andExpect(jsonPath("$.data.data.username").value("nacos"))
                .andExpect(jsonPath("$.data.data.password").value("secret"));
    }

    /**
     * 验证无权限时返回 403 且响应不含密码。
     *
     * @throws Exception 请求执行失败时抛出
     */
    @Test
    void returnsForbiddenWithoutPassword() throws Exception {
        when(credentialApplicationService.find("nacos")).thenReturn(Optional.of(ConsoleDefinition.NACOS));
        when(credentialApplicationService.getCredentials(ConsoleDefinition.NACOS))
                .thenThrow(new AccessDeniedException("no permission"));

        mockMvc.perform(get("/api/system/consoles/nacos/credentials").header(VERSION_HEADER, "1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.data.password").doesNotExist());
    }

    /**
     * 验证未知控制台返回 404。
     *
     * @throws Exception 请求执行失败时抛出
     */
    @Test
    void returnsNotFoundForUnknownConsole() throws Exception {
        when(credentialApplicationService.find("missing")).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/system/consoles/missing/credentials").header(VERSION_HEADER, "1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.data.code").value(404));
    }

    /**
     * 验证 hint 模式响应不含密码字段。
     *
     * @throws Exception 请求执行失败时抛出
     */
    @Test
    void hintModeOmitsPasswordField() throws Exception {
        when(credentialApplicationService.find("nacos")).thenReturn(Optional.of(ConsoleDefinition.NACOS));
        when(credentialApplicationService.getCredentials(ConsoleDefinition.NACOS)).thenReturn(
                ConsoleCredentialResponse.hint("nacos", "nacos", null, "NACOS_ADMIN_PASSWORD"));

        mockMvc.perform(get("/api/system/consoles/nacos/credentials").header(VERSION_HEADER, "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.data.mode").value("hint"))
                .andExpect(jsonPath("$.data.data.password").doesNotExist())
                .andExpect(jsonPath("$.data.data.passwordSource").value("NACOS_ADMIN_PASSWORD"));
    }

}
