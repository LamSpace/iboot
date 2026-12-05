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

package com.iboot.file.infrastructure.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * {@link PermissionScopeClient} 的派生令牌与失败关闭行为测试。
 *
 * <p>数据权限查询必须使用令牌交换得到的派生令牌，交换失败时不得回退原始令牌。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class PermissionScopeClientTest {

    private static final String SCOPE_URL = "http://iboot-system/api/auth/scope";

    private static final String SCOPE_BODY = """
            {"type":"com.iboot.response","data":{"code":200,"data":{
              "dataScope":2,"deptId":3,"visibleDeptIds":[3,4],"superAdmin":false}}}
            """;

    private MockRestServiceServer server;

    private RestClient.Builder builder;

    private PermissionScopeClient client;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PermissionScopeClient(builder, SCOPE_URL, 60,
                (subjectToken, audience, scopes) -> "derived-" + subjectToken);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(Map.of("userId", 1L), null, List.of()));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer tk-1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * 请求携带派生令牌而不是原始令牌。
     */
    @Test
    @DisplayName("数据权限查询使用派生令牌")
    void sendsDerivedToken() {
        server.expect(requestTo(SCOPE_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer derived-tk-1"))
                .andRespond(withSuccess(SCOPE_BODY, MediaType.APPLICATION_JSON));

        FilePermissionScope scope = client.fetchCurrentUserScope();

        assertThat(scope.dataScope()).isEqualTo(2);
        assertThat(scope.visibleDeptIds()).containsExactly(3L, 4L);
        server.verify();
    }

    /**
     * 交换失败时失败关闭，不发起下游请求。
     */
    @Test
    @DisplayName("交换失败时失败关闭")
    void failsClosedWhenExchangeFails() {
        PermissionScopeClient failing = new PermissionScopeClient(builder, SCOPE_URL, 60,
                (subjectToken, audience, scopes) -> {
                    throw new com.iboot.kernel.security.exchange.TokenExchangeException("auth down");
                });

        assertThatThrownBy(failing::fetchCurrentUserScope)
                .isInstanceOf(ScopeUnavailableException.class)
                .hasMessage("无法获取下游访问令牌");
        server.verify();
    }
}
