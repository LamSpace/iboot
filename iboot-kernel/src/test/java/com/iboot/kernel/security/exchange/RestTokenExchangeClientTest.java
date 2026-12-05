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
 * 令牌交换客户端的语义测试。
 *
 * <p>覆盖成功、4xx、5xx、超时与响应不可解析；所有失败都必须失败关闭，且异常消息不包含
 * 令牌或密钥。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class RestTokenExchangeClientTest {

    private static final String TOKEN_URL = "https://iboot-auth/oauth2/token";

    private static final String SUBJECT_TOKEN = "subject-token";

    private MockRestServiceServer server;

    private RestTokenExchangeClient client;

    private TokenExchangeProperties properties;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        properties = new TokenExchangeProperties();
        properties.setEnabled(true);
        properties.setClientSecret("client-secret");
        client = new RestTokenExchangeClient(builder.baseUrl("https://iboot-auth").build(),
                properties, "iboot-ai");
    }

    /**
     * 成功后返回认证服务下发的访问令牌。
     */
    @Test
    @DisplayName("成功交换返回派生令牌")
    void returnsAccessToken() {
        String expectedAuth = "Basic " + Base64.getEncoder()
                .encodeToString("iboot-ai:client-secret".getBytes(StandardCharsets.UTF_8));
        server.expect(requestTo(TOKEN_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, expectedAuth))
                .andRespond(withSuccess("{\"access_token\":\"derived-token\"}", MediaType.APPLICATION_JSON));

        String token = client.exchange(SUBJECT_TOKEN, "iboot-system", Set.of("user:list"));

        assertThat(token).isEqualTo("derived-token");
        server.verify();
    }

    /**
     * 4xx 与 5xx 均转换为失败关闭异常，且不泄露令牌。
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

        assertThatThrownBy(() -> client.exchange(SUBJECT_TOKEN, "iboot-system", Set.of()))
                .isInstanceOf(TokenExchangeException.class)
                .hasMessageNotContaining(SUBJECT_TOKEN)
                .hasMessageNotContaining("client-secret");
    }

    /**
     * 响应无法解析时失败关闭。
     */
    @Test
    @DisplayName("响应不可解析时失败关闭")
    void failsOnUnparseableResponse() {
        server.expect(requestTo(TOKEN_URL)).andRespond(withSuccess("not-json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.exchange(SUBJECT_TOKEN, "iboot-system", Set.of()))
                .isInstanceOf(TokenExchangeException.class);
    }

    /**
     * 未启用时直接失败，不发起网络请求。
     */
    @Test
    @DisplayName("未启用时失败关闭")
    void failsWhenDisabled() {
        properties.setEnabled(false);

        assertThatThrownBy(() -> client.exchange(SUBJECT_TOKEN, "iboot-system", Set.of()))
                .isInstanceOf(TokenExchangeException.class)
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

        assertThatThrownBy(() -> client.exchange(SUBJECT_TOKEN, "iboot-system", Set.of()))
                .isInstanceOf(TokenExchangeException.class)
                .hasMessageContaining("未配置");
    }

    /**
     * 断言交换失败且消息包含指定片段。
     *
     * @param message 期望的消息片段
     */
    private void assertFailedWithMessage(String message) {
        assertThatThrownBy(() -> client.exchange(SUBJECT_TOKEN, "iboot-system", Set.of("user:list")))
                .isInstanceOf(TokenExchangeException.class)
                .hasMessageContaining(message)
                .hasMessageNotContaining(SUBJECT_TOKEN)
                .hasMessageNotContaining("client-secret");
    }
}
