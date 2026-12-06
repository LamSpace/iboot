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

package com.iboot.workflow.infrastructure.agent;

import com.iboot.kernel.agent.AgentTriggerEvent;
import com.iboot.kernel.security.SecurityUtils;
import com.iboot.kernel.security.exchange.TokenExchangeClient;
import com.iboot.kernel.security.exchange.TokenExchangeException;
import com.iboot.workflow.infrastructure.config.AgentTriggerProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * 审批服务的声明式触发客户端。
 *
 * <p>在审批请求线程中捕获用户令牌与权限，异步换取 {@code aud=iboot-ai} 的派生令牌并上报事件。
 * 任何失败只记录日志与指标，不向调用方抛出，也不回滚审批事务。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class AgentTriggerClient {

    private static final Logger log = LoggerFactory.getLogger(AgentTriggerClient.class);

    private static final String BEARER_PREFIX = "Bearer ";

    private static final String METRIC = "iboot.agent.trigger.client";

    private final RestClient restClient;

    private final TokenExchangeClient tokenExchangeClient;

    private final AgentTriggerProperties properties;

    private final Executor executor;

    private final MeterRegistry meterRegistry;

    /**
     * 创建触发客户端。
     *
     * @param restClient          AI 服务客户端
     * @param tokenExchangeClient 令牌交换客户端
     * @param properties          触发配置
     * @param executor            异步发送执行器
     * @param meterRegistry       指标注册表
     */
    public AgentTriggerClient(@Qualifier("agentTriggerRestClient") RestClient restClient,
                              TokenExchangeClient tokenExchangeClient,
                              AgentTriggerProperties properties,
                              @Qualifier("agentTriggerExecutor") Executor executor,
                              MeterRegistry meterRegistry) {
        this.restClient = restClient;
        this.tokenExchangeClient = tokenExchangeClient;
        this.properties = properties;
        this.executor = executor;
        this.meterRegistry = meterRegistry;
    }

    /**
     * 异步上报一次业务事件。
     *
     * <p>必须在审批请求线程调用：用户令牌只能从当前请求读取，异步线程不再持有请求上下文。
     *
     * @param event     事件
     * @param sourceRef 业务引用
     * @param eventId   幂等键
     * @param variables 引用型业务变量
     */
    public void trigger(AgentTriggerEvent event, String sourceRef, String eventId,
                        Map<String, String> variables) {
        if (!properties.isEnabled()) {
            return;
        }
        String token;
        Set<String> permissions;
        try {
            token = SecurityUtils.getCurrentBearerToken();
            permissions = SecurityUtils.getCurrentPermissions();
        } catch (RuntimeException e) {
            count(event, "no_context");
            return;
        }
        if (!permissions.contains("ai:agent:use")) {
            count(event, "no_permission");
            return;
        }
        try {
            executor.execute(() -> send(event, sourceRef, eventId, variables, token, permissions));
        } catch (RejectedExecutionException e) {
            count(event, "unavailable");
            log.warn("智能体触发执行器已关闭：event={}, sourceRef={}", event, sourceRef);
        }
    }

    private void send(AgentTriggerEvent event, String sourceRef, String eventId,
                      Map<String, String> variables, String token, Set<String> permissions) {
        try {
            String derived = tokenExchangeClient.exchange(token, "iboot-ai", permissions);
            restClient.post()
                    .uri("/internal/agent-triggers/runs")
                    .header(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + derived)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("event", event.name(), "sourceRef", sourceRef,
                            "eventId", eventId, "variables", variables))
                    .retrieve()
                    .toBodilessEntity();
            count(event, "success");
        } catch (TokenExchangeException e) {
            count(event, "auth_failed");
            log.warn("智能体触发令牌交换失败：event={}, sourceRef={}", event, sourceRef);
        } catch (HttpClientErrorException e) {
            count(event, "rejected");
            log.warn("智能体触发被拒绝：event={}, sourceRef={}, status={}",
                    event, sourceRef, e.getStatusCode().value());
        } catch (RuntimeException e) {
            count(event, "unavailable");
            log.warn("智能体触发不可用：event={}, sourceRef={}", event, sourceRef);
        }
    }

    private void count(AgentTriggerEvent event, String result) {
        Counter.builder(METRIC)
                .tag("event", event.name())
                .tag("result", result)
                .register(meterRegistry)
                .increment();
    }

}
