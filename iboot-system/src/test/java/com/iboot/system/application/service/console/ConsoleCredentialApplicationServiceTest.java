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

package com.iboot.system.application.service.console;

import com.iboot.system.application.service.ConfigApplicationService;
import com.iboot.system.interfaces.dto.response.ConsoleCredentialResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 控制台凭据应用服务测试。
 *
 * <p>覆盖 full/hint/none 三种展示模式、环境变量覆盖以及按控制台权限拒绝的路径。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class ConsoleCredentialApplicationServiceTest {

    private ConfigApplicationService configApplicationService;

    private MockEnvironment environment;

    private ConsoleCredentialApplicationService service;

    @BeforeEach
    void setUp() {
        configApplicationService = mock(ConfigApplicationService.class);
        environment = new MockEnvironment();
        service = new ConsoleCredentialApplicationService(configApplicationService, environment);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    /**
     * 验证 full 模式返回明文密码，环境变量覆盖数据库值。
     */
    @Test
    void fullModeReturnsPasswordWithEnvironmentOverride() {
        authenticate("governance:nacos");
        environment.setProperty("SYS_CONSOLE_CREDENTIALS_MODE", "full");
        environment.setProperty("SYS_CONSOLE_NACOS_USERNAME", "nacos-admin");
        environment.setProperty("SYS_CONSOLE_NACOS_PASSWORD", "secret");
        when(configApplicationService.getConfigValue("sys.console.nacos.username")).thenReturn("nacos");
        when(configApplicationService.getConfigValue("sys.console.nacos.password-source"))
                .thenReturn("NACOS_ADMIN_PASSWORD");

        ConsoleCredentialResponse response = service.getCredentials(ConsoleDefinition.NACOS);

        assertThat(response.getMode()).isEqualTo("full");
        assertThat(response.getUsername()).isEqualTo("nacos-admin");
        assertThat(response.getPassword()).isEqualTo("secret");
        assertThat(response.getPasswordSource()).isEqualTo("NACOS_ADMIN_PASSWORD");
    }

    /**
     * 验证 hint 模式不返回明文密码，只返回账号与来源。
     */
    @Test
    void hintModeOmitsPassword() {
        authenticate("governance:nacos");
        environment.setProperty("SYS_CONSOLE_NACOS_PASSWORD", "secret");
        when(configApplicationService.getConfigValue("sys.console.nacos.username")).thenReturn("nacos");
        when(configApplicationService.getConfigValue("sys.console.nacos.password-source"))
                .thenReturn("NACOS_ADMIN_PASSWORD");

        ConsoleCredentialResponse response = service.getCredentials(ConsoleDefinition.NACOS);

        assertThat(response.getMode()).isEqualTo("hint");
        assertThat(response.getUsername()).isEqualTo("nacos");
        assertThat(response.getPassword()).isNull();
        assertThat(response.getPasswordSource()).isEqualTo("NACOS_ADMIN_PASSWORD");
    }

    /**
     * 验证无需登录的控制台返回 none，不读取凭据配置。
     */
    @Test
    void noLoginConsoleReturnsNone() {
        authenticate("monitor:sql");

        ConsoleCredentialResponse response = service.getCredentials(ConsoleDefinition.DRUID);

        assertThat(response.getMode()).isEqualTo("none");
        assertThat(response.getUsername()).isNull();
        assertThat(response.getPassword()).isNull();
        verify(configApplicationService, never()).getConfigValue("sys.console.druid.username");
    }

    /**
     * 验证缺少控制台权限时拒绝访问。
     */
    @Test
    void rejectsCallerWithoutConsolePermission() {
        authenticate("monitor:sql");

        assertThatThrownBy(() -> service.getCredentials(ConsoleDefinition.NACOS))
                .isInstanceOf(AccessDeniedException.class);
    }

    /**
     * 验证未知控制台 id 返回空。
     */
    @Test
    void findUnknownConsoleReturnsEmpty() {
        assertThat(service.find("unknown")).isEmpty();
    }

    private void authenticate(String permission) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin", "n/a",
                        List.of(new SimpleGrantedAuthority(permission))));
    }

}
