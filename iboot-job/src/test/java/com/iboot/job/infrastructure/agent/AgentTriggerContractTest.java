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
import com.iboot.job.infrastructure.config.AgentTriggerProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.cloud.contract.stubrunner.junit.StubRunnerExtension;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 调度服务触发客户端的消费者驱动契约测试。
 *
 * <p>从本地仓库加载 AI 服务的契约桩，调用真实客户端，验证请求体、派生令牌与 202 响应。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AgentTriggerContractTest {

    @RegisterExtension
    static final StubRunnerExtension STUBS = new StubRunnerExtension()
            .downloadStubs("com.iboot:iboot-ai:1.0.0:stubs")
            .stubsMode(StubRunnerProperties.StubsMode.LOCAL);

    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer subject-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        Map<String, Object> principal = Map.of("userId", 7L, "username", "alice");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
                List.of(new SimpleGrantedAuthority("ai:agent:use"))));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void triggerMatchesProviderContract() throws Exception {
        URL stubUrl = STUBS.findStubUrl("iboot-ai");
        RestClient restClient = RestClient.builder().baseUrl(stubUrl.toString()).build();
        AgentTriggerProperties properties = new AgentTriggerProperties();
        properties.setEnabled(true);
        Executor executor = Runnable::run;
        AgentTriggerClient client = new AgentTriggerClient(restClient,
                (token, audience, scopes) -> "test-token",
                (audience, scopes) -> "service-token", properties, executor, meterRegistry);

        client.trigger(AgentTriggerEvent.JOB_ANALYZE_REQUESTED, "7", "job:analyze:7:99",
                Map.of("jobId", "7", "logId", "99"));

        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_ANALYZE_REQUESTED").tag("result", "success").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void serviceTriggerMatchesProviderContract() throws Exception {
        URL stubUrl = STUBS.findStubUrl("iboot-ai");
        RestClient restClient = RestClient.builder().baseUrl(stubUrl.toString()).build();
        AgentTriggerProperties properties = new AgentTriggerProperties();
        properties.setEnabled(true);
        AgentTriggerClient client = new AgentTriggerClient(restClient,
                (token, audience, scopes) -> "test-token",
                (audience, scopes) -> "service-token", properties, Runnable::run, meterRegistry);

        client.triggerService(AgentTriggerEvent.JOB_FAILED, "7", "job:failed:7:99",
                Map.of("jobId", "7", "logId", "99"));

        assertThat(meterRegistry.get("iboot.agent.trigger.client")
                .tag("event", "JOB_FAILED").tag("result", "success").counter().count())
                .isEqualTo(1.0);
    }
}
