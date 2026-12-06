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
 * 基于认证服务 {@code /oauth2/token} 的服务令牌客户端。
 *
 * <p>使用调用方自己的客户端标识与密钥执行 {@code client_credentials}，请求限定受众与 scope。
 * 任何失败都转换为 {@link ServiceTokenException}，不回退到用户令牌、PAT 或匿名调用。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class RestServiceTokenClient implements ServiceTokenClient {

    private static final String GRANT_TYPE = "client_credentials";

    private static final String TOKEN_PATH = "/oauth2/token";

    private final RestClient restClient;

    private final TokenExchangeProperties properties;

    private final String clientId;

    /**
     * 创建客户端。
     *
     * @param restClient 指向认证服务的客户端
     * @param properties 客户端配置
     * @param clientId 调用方客户端标识
     */
    public RestServiceTokenClient(RestClient restClient, TokenExchangeProperties properties,
                                  String clientId) {
        this.restClient = restClient;
        this.properties = properties;
        this.clientId = clientId;
    }

    /**
     * 获取服务令牌。
     *
     * @param audience 目标受众
     * @param scopes 请求的权限码集合，可为空
     * @return 服务令牌原文
     * @throws ServiceTokenException 未启用、配置缺失、认证服务不可用或请求被拒绝时抛出
     */
    @Override
    public String token(String audience, Set<String> scopes) {
        if (!properties.isEnabled()) {
            throw new ServiceTokenException("服务令牌获取未启用");
        }
        if (audience == null || audience.isBlank()) {
            throw new ServiceTokenException("缺少服务令牌受众");
        }
        if (clientId == null || clientId.isBlank()
                || properties.getClientSecret() == null || properties.getClientSecret().isBlank()) {
            throw new ServiceTokenException("服务令牌客户端未配置");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", GRANT_TYPE);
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
                throw new ServiceTokenException("认证服务未返回服务令牌");
            }
            return token.toString();
        } catch (ServiceTokenException e) {
            throw e;
        } catch (RestClientResponseException e) {
            throw new ServiceTokenException("服务令牌获取被拒绝：HTTP " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new ServiceTokenException("服务令牌请求失败", e);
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
