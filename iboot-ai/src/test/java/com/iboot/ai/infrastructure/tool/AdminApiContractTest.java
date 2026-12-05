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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.cloud.contract.stubrunner.junit.StubRunnerExtension;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.web.client.RestClient;

import com.iboot.ai.testsupport.StubTokenExchangeClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 管理端工具客户端的消费者驱动契约测试。
 *
 * <p>从本地仓库加载 system 与 monitor 的契约桩，调用真实的 {@link AdminApiClient}，
 * 验证用户列表与登录日志分别返回契约声明的响应信封。登录日志由 monitor 提供。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AdminApiContractTest {

    /**
     * 从本地仓库加载系统服务的契约桩。
     */
    @RegisterExtension
    static final StubRunnerExtension STUBS = new StubRunnerExtension()
            .downloadStubs("com.iboot:iboot-system:1.0.0:stubs")
            .stubsMode(StubRunnerProperties.StubsMode.LOCAL);

    /**
     * 从本地仓库加载监控服务的契约桩。
     */
    @RegisterExtension
    static final StubRunnerExtension MONITOR_STUBS = new StubRunnerExtension()
            .downloadStubs("com.iboot:iboot-monitor:1.0.0:stubs")
            .stubsMode(StubRunnerProperties.StubsMode.LOCAL);

    /**
     * 验证用户列表返回契约中的分页信封与用户字段。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void queryUsersReturnsProviderContractEnvelope() throws Exception {
        String body = client(systemUrl(), monitorUrl()).queryUsers("test-token", null, null, 1, 200);

        assertThat(body).contains("\"total\":1");
        assertThat(body).contains("\"username\":\"alice\"");
    }

    /**
     * 验证登录日志请求到达 monitor 桩并返回契约中的分页信封。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void queryLoginLogsReturnsMonitorContractEnvelope() throws Exception {
        String body = client(systemUrl(), monitorUrl())
                .queryLoginLogs("test-token", null, null, null, null, null, 1, 10);

        assertThat(body).contains("\"total\":1");
        assertThat(body).contains("\"username\":\"admin\"");
    }

    private String systemUrl() throws Exception {
        return STUBS.findStubUrl("iboot-system").toString();
    }

    private String monitorUrl() throws Exception {
        return MONITOR_STUBS.findStubUrl("iboot-monitor").toString();
    }

    private AdminApiClient client(String adminUrl, String monitorUrl) {
        RestClient admin = RestClient.builder().baseUrl(adminUrl).build();
        RestClient monitor = RestClient.builder().baseUrl(monitorUrl).build();
        return new AdminApiClient(admin, monitor, new StubTokenExchangeClient(true));
    }
}
