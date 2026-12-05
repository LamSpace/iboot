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

package com.iboot.ai.infrastructure.security;

import com.iboot.ai.infrastructure.config.AiProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.cloud.contract.stubrunner.junit.StubRunnerExtension;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URL;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 数据权限范围客户端的消费者驱动契约测试。
 *
 * <p>从本地仓库加载系统服务的契约桩，调用真实的 {@link PermissionScopeClient}，
 * 验证客户端能从契约响应解析出用户标识与超级管理员标记。不启动 Spring 上下文、
 * 注册中心或数据库。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class PermissionScopeContractTest {

    /**
     * 从本地仓库加载系统服务的契约桩。
     */
    @RegisterExtension
    static final StubRunnerExtension STUBS = new StubRunnerExtension()
            .downloadStubs("com.iboot:iboot-system:1.0.0:stubs")
            .stubsMode(StubRunnerProperties.StubsMode.LOCAL);

    /**
     * 准备当前用户与 Bearer 令牌，供客户端读取。
     */
    @BeforeEach
    void setUpSecurityContext() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer test-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                Map.of("userId", 101L, "username", "rag_dept"), null, List.of()));
    }

    /**
     * 清理安全上下文与请求上下文。
     */
    @AfterEach
    void clearSecurityContext() {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    /**
     * 验证客户端从契约响应解析用户标识与超级管理员标记。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void parsesUserScopeFromProviderContract() throws Exception {
        PermissionScope scope = client().fetchCurrentUserScope();

        assertThat(scope.userId()).isEqualTo(101L);
        assertThat(scope.superAdmin()).isFalse();
    }

    private PermissionScopeClient client() throws Exception {
        URL stubUrl = STUBS.findStubUrl("iboot-system");
        AiProperties properties = new AiProperties();
        properties.getPermission().setScopeUrl(stubUrl + "/api/auth/scope");
        properties.getPermission().setCacheSeconds(60);
        return new PermissionScopeClient(RestClient.builder(), properties,
                new com.iboot.ai.testsupport.StubTokenExchangeClient(true));
    }
}
