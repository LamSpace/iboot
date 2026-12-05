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

import java.net.URL;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 调度工具客户端的消费者驱动契约测试。
 *
 * <p>从本地仓库加载调度服务的契约桩，调用真实的 {@link JobApiClient}，
 * 验证备份概览与触发备份返回契约声明的响应信封。不启动 Spring 上下文、
 * 注册中心或数据库。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class JobApiContractTest {

    /**
     * 从本地仓库加载调度服务的契约桩。
     */
    @RegisterExtension
    static final StubRunnerExtension STUBS = new StubRunnerExtension()
            .downloadStubs("com.iboot:iboot-job:1.0.0:stubs")
            .stubsMode(StubRunnerProperties.StubsMode.LOCAL);

    /**
     * 验证备份概览返回契约中的开关与统计字段。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void backupSummaryReturnsProviderContract() throws Exception {
        String body = client().backupSummary("test-token");

        assertThat(body).contains("\"enabled\":true");
        assertThat(body).contains("\"totalCount\":1");
    }

    /**
     * 验证触发备份返回契约中的运行中记录。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void triggerBackupReturnsProviderContract() throws Exception {
        String body = client().triggerBackup("test-token");

        assertThat(body).contains("\"backupNo\":\"B20261101-1\"");
        assertThat(body).contains("\"status\":\"RUNNING\"");
    }

    private JobApiClient client() throws Exception {
        URL stubUrl = STUBS.findStubUrl("iboot-job");
        return new JobApiClient(RestClient.builder().baseUrl(stubUrl.toString()).build(),
                new com.iboot.ai.testsupport.StubTokenExchangeClient(true));
    }
}
