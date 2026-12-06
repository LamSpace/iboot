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

package com.iboot.job.infrastructure.agent;

import com.iboot.kernel.agent.AgentTriggerEvent;
import com.iboot.kernel.security.Constants;
import com.iboot.kernel.security.exchange.ServiceTokenClient;
import com.iboot.kernel.security.exchange.ServiceTokenException;
import com.iboot.kernel.security.exchange.TokenExchangeClient;
import com.iboot.job.infrastructure.config.AgentTriggerProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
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
import java.util.Set;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/**
 * 调度服务触发客户端测试。
 *
 * <p>覆盖派生令牌、请求体、成功指标、下游失败吞噬与权限/开关短路。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentTriggerClientTest {

    private MockRestServiceServer server;

    private TokenExchangeClient tokenExchangeClient;

    private ServiceTokenClient serviceTokenClient;

    private AgentTriggerProperties properties;

    private SimpleMeterRegistry meterRegistry;

    private AgentTriggerClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ai.test");
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient restClient = builder.build();
        tokenExchangeClient = mock(TokenExchangeClient.class);
        serviceTokenClient = mock(ServiceTokenClient.class);
        properties = new AgentTriggerProperties();
        properties.setEnabled(true);
        meterRegistry = new SimpleMeterRegistry();
        Executor executor = Runnable::run;
        client = new AgentTriggerClient(restClient, tokenExchangeClient, serviceTokenClient,
                properties, executor, meterRegistry);
        authenticate("ai:agent:use");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void sendsDerivedTokenAndEvent() {
        when(tokenExchangeClient.exchange(eq("subject-token"), eq("iboot-ai"), any()))
                .thenReturn("derived-token");
        server.expect(requestTo("http://ai.test/internal/agent-triggers/runs"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer derived-token"))
                .andExpect(content().json("""
                        {"event":"JOB_ANALYZE_REQUESTED","sourceRef":"7","eventId":"job:analyze:7:99",
                         "variables":{"jobId":"7","logId":"99"}}
                        """))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON));

        client.trigger(AgentTriggerEvent.JOB_ANALYZE_REQUESTED, "7", "job:analyze:7:99",
                Map.of("jobId", "7", "logId", "99"));

        server.verify();
        verify(tokenExchangeClient).exchange("subject-token", "iboot-ai", Set.of("ai:agent:use"));
        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_ANALYZE_REQUESTED").tag("result", "success").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void swallowsDownstreamFailure() {
        when(tokenExchangeClient.exchange(any(), any(), any())).thenReturn("derived-token");
        server.expect(requestTo("http://ai.test/internal/agent-triggers/runs"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatCode(() -> client.trigger(AgentTriggerEvent.JOB_ANALYZE_REQUESTED, "7", "job:analyze:7:99",
                Map.of("jobId", "7", "logId", "99"))).doesNotThrowAnyException();

        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_ANALYZE_REQUESTED").tag("result", "unavailable").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void swallowsTokenExchangeFailure() {
        when(tokenExchangeClient.exchange(any(), any(), any()))
                .thenThrow(new com.iboot.kernel.security.exchange.TokenExchangeException("auth down"));

        assertThatCode(() -> client.trigger(AgentTriggerEvent.JOB_ANALYZE_REQUESTED, "7", "job:analyze:7:99",
                Map.of("jobId", "7", "logId", "99"))).doesNotThrowAnyException();

        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_ANALYZE_REQUESTED").tag("result", "auth_failed").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void skipsWhenDisabled() {
        properties.setEnabled(false);

        client.trigger(AgentTriggerEvent.JOB_ANALYZE_REQUESTED, "7", "job:analyze:7:99", Map.of());

        server.verify();
    }

    @Test
    void skipsWithoutAgentPermission() {
        authenticate("other:permission");

        client.trigger(AgentTriggerEvent.JOB_ANALYZE_REQUESTED, "7", "job:analyze:7:99", Map.of());

        server.verify();
        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_ANALYZE_REQUESTED").tag("result", "no_permission").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void serviceTriggerUsesServiceTokenWithoutUserContext() {
        when(serviceTokenClient.token("iboot-ai", Set.of("ai:agent:use", "job:list", "job:log")))
                .thenReturn("service-token");
        server.expect(requestTo("http://ai.test/internal/agent-triggers/runs"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer service-token"))
                .andExpect(content().json("""
                        {"event":"JOB_FAILED","sourceRef":"7","eventId":"job:failed:7:99",
                         "variables":{"jobId":"7","logId":"99"}}
                        """))
                .andRespond(withStatus(HttpStatus.ACCEPTED));
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();

        client.triggerService(AgentTriggerEvent.JOB_FAILED, "7", "job:failed:7:99",
                Map.of("jobId", "7", "logId", "99"));

        server.verify();
        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_FAILED").tag("result", "success").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void serviceTriggerSwallowsTokenFailure() {
        when(serviceTokenClient.token(any(), any()))
                .thenThrow(new ServiceTokenException("auth down"));

        assertThatCode(() -> client.triggerService(AgentTriggerEvent.JOB_FAILED, "7",
                "job:failed:7:99", Map.of())).doesNotThrowAnyException();

        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_FAILED").tag("result", "auth_failed").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void serviceTriggerSkipsWhenDisabled() {
        properties.setEnabled(false);

        client.triggerService(AgentTriggerEvent.JOB_FAILED, "7", "job:failed:7:99", Map.of());

        server.verify();
    }

    private void authenticate(String... authorities) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer subject-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        Map<String, Object> principal = Map.of("userId", 7L, "username", "alice");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
                List.of(authorities).stream().map(org.springframework.security.core.authority.SimpleGrantedAuthority::new)
                        .toList()));
    }
}
