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
 * 调度服务的下游客户端。
 *
 * <p>以调用者身份代理访问 {@code iboot-job} 的内部工具端点：备份概览与触发、任务列表、
 * 执行日志与立即执行。权限与数据范围由调度服务自行校验，本类不复刻鉴权逻辑。响应以原始
 * JSON 字符串返回，由 {@link ToolResultTrimmer} 负责裁剪。
 *
 * <p>与 {@link AdminApiClient} 分开的原因是两者指向不同的服务：备份与任务已随拆分迁到调度服务，
 * 而用户与登录日志分别由系统服务与监控服务提供。两个客户端都按注册中心里的服务名寻址。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class JobApiClient {

    private static final String BEARER_PREFIX = "Bearer ";

    private static final String VERSION_HEADER = "Accept-Version";

    private static final String VERSION = "1";

    private final RestClient restClient;

    private final TokenExchangeClient tokenExchangeClient;

    /**
     * 创建客户端。
     *
     * @param restClient 指向调度服务的 REST 客户端
     * @param tokenExchangeClient 令牌交换客户端
     */
    public JobApiClient(@Qualifier("jobRestClient") RestClient restClient,
                        TokenExchangeClient tokenExchangeClient) {
        this.restClient = restClient;
        this.tokenExchangeClient = tokenExchangeClient;
    }

    /**
     * 查询备份概览。
     *
     * @param token 调用者令牌
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String backupSummary(String token) {
        requireToken(token);
        return get(exchange(token, Set.of("backup:record:list")),
                "/internal/agent-tools/job/backups/summary", Map.of());
    }

    /**
     * 触发一次手动备份。
     *
     * @param token 调用者令牌
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String triggerBackup(String token) {
        requireToken(token);
        return post(exchange(token, Set.of("backup:record:create")), "/internal/agent-tools/job/backups");
    }

    /**
     * 分页查询定时任务。
     *
     * @param token    调用者令牌
     * @param jobName  任务名称关键字，可为 {@code null}
     * @param status   状态：0-暂停，1-正常；可为 {@code null}
     * @param pageNum  页码
     * @param pageSize 每页数量
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String jobs(String token, String jobName, Integer status, int pageNum, int pageSize) {
        requireToken(token);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("pageNum", pageNum);
        params.put("pageSize", pageSize);
        params.put("jobName", jobName);
        params.put("status", status);
        return get(exchange(token, Set.of("job:list")), "/internal/agent-tools/job/list", params);
    }

    /**
     * 分页查询指定任务的执行日志。
     *
     * @param token    调用者令牌
     * @param jobId    任务 ID
     * @param pageNum  页码
     * @param pageSize 每页数量
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String jobLogs(String token, long jobId, int pageNum, int pageSize) {
        requireToken(token);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("pageNum", pageNum);
        params.put("pageSize", pageSize);
        return get(exchange(token, Set.of("job:log")),
                "/internal/agent-tools/job/" + jobId + "/logs", params);
    }

    /**
     * 立即执行一次任务。
     *
     * @param token 调用者令牌
     * @param jobId 任务 ID
     * @return 原始响应 JSON
     * @throws AdminApiException 下游不可用或返回错误
     */
    public String runJob(String token, long jobId) {
        requireToken(token);
        return post(exchange(token, Set.of("job:run")), "/internal/agent-tools/job/" + jobId + "/run");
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
            throw new AdminApiException(0, "job 服务不可用", e);
        }
    }

    private String post(String derived, String path) {
        try {
            return restClient.post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + derived)
                    .header(VERSION_HEADER, VERSION)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new AdminApiException(e.getStatusCode().value(), downstreamMessage(e), e);
        } catch (RuntimeException e) {
            throw new AdminApiException(0, "job 服务不可用", e);
        }
    }

    private void requireToken(String token) {
        if (token == null || token.isBlank()) {
            throw new AdminApiException(401, "缺少登录令牌");
        }
    }

    /**
     * 为下游调用换取派生令牌。
     *
     * @param token 调用者原始令牌
     * @param scopes 请求的权限码
     * @return 派生令牌
     * @throws AdminApiException 交换失败时抛出，不回退原始令牌
     */
    private String exchange(String token, Set<String> scopes) {
        try {
            return tokenExchangeClient.exchange(token, "iboot-job", scopes);
        } catch (TokenExchangeException e) {
            throw new AdminApiException(0, "无法获取下游访问令牌", e);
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
}
