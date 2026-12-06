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

package com.iboot.ai.infrastructure.tool;

import com.iboot.kernel.security.exchange.TokenExchangeClient;
import com.iboot.kernel.security.exchange.TokenExchangeException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 以调用者身份代理访问 system 与 monitor 的内部工具端点。
 *
 * <p>用户数据经系统服务，登录日志经监控服务；所有请求携带调用者的派生令牌与固定的
 * API 版本头，权限与数据范围由提供者校验，本类不复刻鉴权逻辑。响应以原始 JSON 字符串
 * 返回，由 {@link ToolResultTrimmer} 负责裁剪。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class AdminApiClient {

    private static final String BEARER_PREFIX = "Bearer ";

    private static final String VERSION_HEADER = "Accept-Version";

    private static final String VERSION = "1";

    private final RestClient adminRestClient;

    private final RestClient monitorRestClient;

    private final TokenExchangeClient tokenExchangeClient;

    /**
     * 创建客户端。
     *
     * @param adminRestClient   指向系统服务的 REST 客户端
     * @param monitorRestClient 指向监控服务的 REST 客户端
     * @param tokenExchangeClient 令牌交换客户端
     */
    public AdminApiClient(@Qualifier("adminRestClient") RestClient adminRestClient,
                          @Qualifier("monitorRestClient") RestClient monitorRestClient,
                          TokenExchangeClient tokenExchangeClient) {
        this.adminRestClient = adminRestClient;
        this.monitorRestClient = monitorRestClient;
        this.tokenExchangeClient = tokenExchangeClient;
    }

    /**
     * 查询用户列表。
     *
     * @param token    调用者令牌
     * @param username 用户名关键字，可为 {@code null}
     * @param status   状态 0-停用 1-启用，可为 {@code null}
     * @param pageNum  页码
     * @param pageSize 每页数量
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String queryUsers(String token, String username, Integer status, int pageNum, int pageSize) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("pageNum", pageNum);
        params.put("pageSize", pageSize);
        params.put("username", username);
        params.put("status", status);
        return get(adminRestClient, exchange(token, "iboot-system", Set.of("user:list")),
                "/internal/agent-tools/system/users", params);
    }

    /**
     * 查询登录日志列表。
     *
     * @param token     调用者令牌
     * @param username  用户名关键字，可为 {@code null}
     * @param ipAddress IP 关键字，可为 {@code null}
     * @param status    状态 0-失败 1-成功，可为 {@code null}
     * @param beginTime 开始时间，格式 {@code yyyy-MM-dd HH:mm:ss}，可为 {@code null}
     * @param endTime   结束时间，格式同上，可为 {@code null}
     * @param pageNum   页码
     * @param pageSize  每页数量
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String queryLoginLogs(String token, String username, String ipAddress, Integer status,
                                 String beginTime, String endTime, int pageNum, int pageSize) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("pageNum", pageNum);
        params.put("pageSize", pageSize);
        params.put("username", username);
        params.put("ipAddress", ipAddress);
        params.put("status", status);
        params.put("beginTime", beginTime);
        params.put("endTime", endTime);
        return get(monitorRestClient, exchange(token, "iboot-monitor", Set.of("loginlog:list")),
                "/internal/agent-tools/monitor/login-logs", params);
    }

    /**
     * 为下游调用换取派生令牌。
     *
     * @param token 调用者原始令牌
     * @param audience 目标服务受众
     * @param scopes 请求的权限码
     * @return 派生令牌
     * @throws AdminApiException 交换失败时抛出，不回退原始令牌
     */
    private String exchange(String token, String audience, Set<String> scopes) {
        requireToken(token);
        try {
            return tokenExchangeClient.exchange(token, audience, scopes);
        } catch (TokenExchangeException e) {
            throw new AdminApiException(0, "无法获取下游访问令牌", e);
        }
    }

    private String get(RestClient restClient, String token, String path, Map<String, Object> params) {
        requireToken(token);
        try {
            return restClient.get()
                    .uri(builder -> {
                        builder.path(path);
                        params.forEach((key, value) -> {
                            if (value != null) {
                                builder.queryParam(key, value);
                            }
                        });
                        return builder.build();
                    })
                    .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + token)
                    .header(VERSION_HEADER, VERSION)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new AdminApiException(e.getStatusCode().value(), downstreamMessage(e), e);
        } catch (RuntimeException e) {
            throw new AdminApiException(0, "admin 服务不可用", e);
        }
    }

    private String downstreamMessage(RestClientResponseException e) {
        if (e.getStatusCode().value() == 403) {
            return "无权访问下游接口";
        }
        if (e.getStatusCode().value() == 401) {
            return "登录态已失效";
        }
        return "下游接口返回 " + e.getStatusCode().value();
    }

    private void requireToken(String token) {
        if (token == null || token.isBlank()) {
            throw new AdminApiException(401, "缺少登录令牌");
        }
    }
}
