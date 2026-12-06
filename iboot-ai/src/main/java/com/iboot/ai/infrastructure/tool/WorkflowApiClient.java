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
 * 审批服务的下游客户端。
 *
 * <p>以调用者身份代理访问 {@code iboot-workflow} 的内部工具端点：用户身份、权限与数据范围
 * 由审批服务自行校验，本类不复刻鉴权逻辑。响应以原始 JSON 字符串返回，由
 * {@link ToolResultTrimmer} 负责裁剪。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class WorkflowApiClient {

    private static final String BEARER_PREFIX = "Bearer ";

    private static final String VERSION_HEADER = "Accept-Version";

    private static final String VERSION = "1";

    private static final String AUDIENCE = "iboot-workflow";

    private static final String PERMISSION = "approval:approve";

    private final RestClient restClient;

    private final TokenExchangeClient tokenExchangeClient;

    /**
     * 创建客户端。
     *
     * @param restClient          指向审批服务的 REST 客户端
     * @param tokenExchangeClient 令牌交换客户端
     */
    public WorkflowApiClient(@Qualifier("workflowRestClient") RestClient restClient,
                             TokenExchangeClient tokenExchangeClient) {
        this.restClient = restClient;
        this.tokenExchangeClient = tokenExchangeClient;
    }

    /**
     * 查询当前用户待办。
     *
     * @param token    调用者令牌
     * @param pageNum  页码
     * @param pageSize 每页数量
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String todo(String token, int pageNum, int pageSize) {
        requireToken(token);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("pageNum", pageNum);
        params.put("pageSize", pageSize);
        return get(exchange(token), "/internal/agent-tools/approval/todo", params);
    }

    /**
     * 查询申请详情与审批历史。
     *
     * @param token 调用者令牌
     * @param id    申请 ID
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String detail(String token, long id) {
        requireToken(token);
        return get(exchange(token), "/internal/agent-tools/approval/" + id, Map.of());
    }

    /**
     * 审批通过。
     *
     * @param token   调用者令牌
     * @param id      申请 ID
     * @param comment 审批意见，可为 {@code null}
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String approve(String token, long id, String comment) {
        requireToken(token);
        return post(exchange(token), "/internal/agent-tools/approval/" + id + "/approve", comment);
    }

    /**
     * 审批驳回。
     *
     * @param token   调用者令牌
     * @param id      申请 ID
     * @param comment 驳回原因
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String reject(String token, long id, String comment) {
        requireToken(token);
        return post(exchange(token), "/internal/agent-tools/approval/" + id + "/reject", comment);
    }

    private String exchange(String token) {
        try {
            return tokenExchangeClient.exchange(token, AUDIENCE, Set.of(PERMISSION));
        } catch (TokenExchangeException e) {
            throw new AdminApiException(0, "无法获取下游访问令牌", e);
        }
    }

    private String get(String derived, String path, Map<String, Object> params) {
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
                    .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + derived)
                    .header(VERSION_HEADER, VERSION)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new AdminApiException(e.getStatusCode().value(), downstreamMessage(e), e);
        } catch (RuntimeException e) {
            throw new AdminApiException(0, "workflow 服务不可用", e);
        }
    }

    private String post(String derived, String path, String comment) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("comment", comment);
        try {
            return restClient.post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + derived)
                    .header(VERSION_HEADER, VERSION)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new AdminApiException(e.getStatusCode().value(), downstreamMessage(e), e);
        } catch (RuntimeException e) {
            throw new AdminApiException(0, "workflow 服务不可用", e);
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
