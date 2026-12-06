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

package com.iboot.kernel.security.exchange;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

/**
 * 服务令牌客户端的语义测试。
 *
 * <p>覆盖成功、4xx、5xx、超时、缺少令牌字段与配置缺失；所有失败都必须失败关闭，
 * 且异常消息不包含客户端密钥。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class RestServiceTokenClientTest {

    private static final String TOKEN_URL = "https://iboot-auth/oauth2/token";

    private MockRestServiceServer server;

    private RestServiceTokenClient client;

    private TokenExchangeProperties properties;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        properties = new TokenExchangeProperties();
        properties.setEnabled(true);
        properties.setClientSecret("client-secret");
        client = new RestServiceTokenClient(builder.baseUrl("https://iboot-auth").build(),
                properties, "iboot-job");
    }

    /**
     * 成功后返回认证服务下发的服务令牌。
     */
    @Test
    @DisplayName("成功获取服务令牌")
    void returnsAccessToken() {
        String expectedAuth = "Basic " + Base64.getEncoder()
                .encodeToString("iboot-job:client-secret".getBytes(StandardCharsets.UTF_8));
        server.expect(requestTo(TOKEN_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, expectedAuth))
                .andRespond(withSuccess("{\"access_token\":\"service-token\"}", MediaType.APPLICATION_JSON));

        String token = client.token("iboot-ai", Set.of("ai:agent:use"));

        assertThat(token).isEqualTo("service-token");
        server.verify();
    }

    /**
     * 4xx 与 5xx 均转换为失败关闭异常。
     */
    @Test
    @DisplayName("HTTP 错误失败关闭")
    void failsOnHttpErrors() {
        server.expect(requestTo(TOKEN_URL)).andRespond(withUnauthorizedRequest());
        assertFailedWithMessage("HTTP 401");

        server.reset();
        server.expect(requestTo(TOKEN_URL)).andRespond(withServerError());
        assertFailedWithMessage("HTTP 500");
    }

    /**
     * 网络超时失败关闭。
     */
    @Test
    @DisplayName("网络超时失败关闭")
    void failsOnTimeout() {
        server.expect(requestTo(TOKEN_URL)).andRespond(withException(new SocketTimeoutException("timeout")));

        assertThatThrownBy(() -> client.token("iboot-ai", Set.of()))
                .isInstanceOf(ServiceTokenException.class)
                .hasMessageNotContaining("client-secret");
    }

    /**
     * 响应缺少 access_token 时失败关闭。
     */
    @Test
    @DisplayName("响应缺少令牌时失败关闭")
    void failsWithoutAccessToken() {
        server.expect(requestTo(TOKEN_URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.token("iboot-ai", Set.of()))
                .isInstanceOf(ServiceTokenException.class)
                .hasMessageContaining("未返回服务令牌");
    }

    /**
     * 未启用时直接失败，不发起网络请求。
     */
    @Test
    @DisplayName("未启用时失败关闭")
    void failsWhenDisabled() {
        properties.setEnabled(false);

        assertThatThrownBy(() -> client.token("iboot-ai", Set.of()))
                .isInstanceOf(ServiceTokenException.class)
                .hasMessageContaining("未启用");
        server.verify();
    }

    /**
     * 缺少客户端密钥时失败关闭。
     */
    @Test
    @DisplayName("缺少客户端密钥时失败关闭")
    void failsWithoutClientSecret() {
        properties.setClientSecret("");

        assertThatThrownBy(() -> client.token("iboot-ai", Set.of()))
                .isInstanceOf(ServiceTokenException.class)
                .hasMessageContaining("未配置");
    }

    /**
     * 缺少受众时失败关闭。
     */
    @Test
    @DisplayName("缺少受众时失败关闭")
    void failsWithoutAudience() {
        assertThatThrownBy(() -> client.token("", Set.of()))
                .isInstanceOf(ServiceTokenException.class)
                .hasMessageContaining("缺少服务令牌受众");
    }

    /**
     * 断言失败且消息包含指定片段。
     *
     * @param message 期望的消息片段
     */
    private void assertFailedWithMessage(String message) {
        assertThatThrownBy(() -> client.token("iboot-ai", Set.of("ai:agent:use")))
                .isInstanceOf(ServiceTokenException.class)
                .hasMessageContaining(message)
                .hasMessageNotContaining("client-secret");
    }
}
