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

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

/**
 * 基于 RFC 8693 的令牌交换客户端。
 *
 * <p>使用 {@code client_secret_basic} 向认证服务的 {@code /oauth2/token} 提交表单，换取限定
 * 受众与权限的派生令牌。所有失败都转换为 {@link TokenExchangeException}，异常消息不包含
 * 令牌、客户端密钥或响应原文。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class RestTokenExchangeClient implements TokenExchangeClient {

    private static final String GRANT_TYPE = "urn:ietf:params:oauth:grant-type:token-exchange";

    private static final String ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token";

    private static final String TOKEN_PATH = "/oauth2/token";

    private final RestClient restClient;

    private final TokenExchangeProperties properties;

    private final String clientId;

    /**
     * 创建客户端。
     *
     * @param restClient 指向认证服务的负载均衡客户端
     * @param properties 交换配置
     * @param clientId 已解析的调用方客户端标识
     */
    public RestTokenExchangeClient(RestClient restClient, TokenExchangeProperties properties,
                                   String clientId) {
        this.restClient = restClient;
        this.properties = properties;
        this.clientId = clientId;
    }

    /**
     * 交换派生令牌。
     *
     * @param subjectToken 当前用户的原始访问令牌
     * @param audience 目标服务受众
     * @param scopes 请求的权限码集合，可为空
     * @return 派生令牌原文
     * @throws TokenExchangeException 未启用、配置缺失、认证服务不可用或请求被拒绝时抛出
     */
    @Override
    public String exchange(String subjectToken, String audience, Set<String> scopes) {
        if (!properties.isEnabled()) {
            throw new TokenExchangeException("令牌交换未启用");
        }
        if (subjectToken == null || subjectToken.isBlank()) {
            throw new TokenExchangeException("缺少主体令牌");
        }
        if (clientId == null || clientId.isBlank()
                || properties.getClientSecret() == null || properties.getClientSecret().isBlank()) {
            throw new TokenExchangeException("令牌交换客户端未配置");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", GRANT_TYPE);
        form.add("subject_token", subjectToken);
        form.add("subject_token_type", ACCESS_TOKEN_TYPE);
        form.add("requested_token_type", ACCESS_TOKEN_TYPE);
        form.add("audience", audience);
        if (scopes != null && !scopes.isEmpty()) {
            form.add("scope", String.join(" ", scopes));
        }
        try {
            Map<String, Object> response = restClient.post()
                    .uri(TOKEN_PATH)
                    .header(HttpHeaders.AUTHORIZATION, basicAuth())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(form)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            Object token = response == null ? null : response.get("access_token");
            if (token == null || token.toString().isBlank()) {
                throw new TokenExchangeException("认证服务未返回访问令牌");
            }
            return token.toString();
        } catch (TokenExchangeException e) {
            throw e;
        } catch (RestClientResponseException e) {
            throw new TokenExchangeException("令牌交换被拒绝：HTTP " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new TokenExchangeException("令牌交换请求失败", e);
        }
    }

    /**
     * 构造客户端认证头。
     *
     * @return Basic 认证头值
     */
    private String basicAuth() {
        String credentials = clientId + ":" + properties.getClientSecret();
        return "Basic " + Base64.getEncoder()
                .encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }
}
