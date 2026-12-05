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

package com.iboot.monitor.infrastructure.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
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
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * {@link PermissionScopeClient} 的行为测试。
 *
 * <p>覆盖三条对外承诺：带调用者令牌请求系统服务、结果按用户缓存、下游不可用时失败关闭。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class PermissionScopeClientTest {

    private static final String SCOPE_URL = "http://admin.test/api/auth/scope";

    private static final String SCOPE_BODY = """
            {"type":"com.iboot.response","data":{"code":200,"data":{
              "dataScope":2,"deptId":3,"visibleDeptIds":[3,4],"superAdmin":false}}}
            """;

    private MockRestServiceServer server;

    private PermissionScopeClient client;

    private RestClient.Builder builder;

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
     * 解析数据权限范围，并携带调用者令牌。
     */
    @Test
    void parsesScopeWithCallerToken() {
        server.expect(requestTo(SCOPE_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer derived-tk-1"))
                .andRespond(withSuccess(SCOPE_BODY, MediaType.APPLICATION_JSON));

        MonitorPermissionScope scope = client.fetchCurrentUserScope();

        assertThat(scope.dataScope()).isEqualTo(2);
        assertThat(scope.deptId()).isEqualTo(3L);
        assertThat(scope.visibleDeptIds()).containsExactly(3L, 4L);
        assertThat(scope.superAdmin()).isFalse();
        server.verify();
    }

    /**
     * 同一用户的第二次查询命中缓存，不再发起请求。
     */
    @Test
    void cachesPerUser() {
        server.expect(requestTo(SCOPE_URL))
                .andRespond(withSuccess(SCOPE_BODY, MediaType.APPLICATION_JSON));

        client.fetchCurrentUserScope();
        client.fetchCurrentUserScope();

        server.verify();
    }

    /**
     * 交换失败时失败关闭，不向系统服务发起请求。
     */
    @Test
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

    /**
     * 配置键必须落在 monitor 命名空间。
     *
     * <p>拆分时从 job 复制了实现，键名一直沿用 {@code iboot.job.permission.*}，
     * 使本服务的配置与环境变量从未生效。本用例锁定键名，防止再次错位。
     */
    @Test
    void bindsScopeUrlFromMonitorNamespace() {
        RestClient.Builder builder = RestClient.builder();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withBean("loadBalancedRestClientBuilder", RestClient.Builder.class, () -> builder)
                .withBean(com.iboot.kernel.security.exchange.TokenExchangeClient.class,
                        () -> (subjectToken, audience, scopes) -> subjectToken)
                .withBean(PermissionScopeClient.class)
                .withPropertyValues("iboot.monitor.permission.scope-url=http://sentinel.test/api/auth/scope")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    PermissionScopeClient bound = context.getBean(PermissionScopeClient.class);
                    assertThat(ReflectionTestUtils.getField(bound, "scopeUrl"))
                            .isEqualTo("http://sentinel.test/api/auth/scope");
                });
    }

    /**
     * 下游不可用时失败关闭，不返回未过滤的结果。
     */
    @Test
    void failsClosedWhenDownstreamUnavailable() {
        server.expect(requestTo(SCOPE_URL))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.fetchCurrentUserScope())
                .isInstanceOf(ScopeUnavailableException.class);
    }
}
