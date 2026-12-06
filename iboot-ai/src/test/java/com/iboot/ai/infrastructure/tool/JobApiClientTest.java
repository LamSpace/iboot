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

import com.iboot.ai.testsupport.StubTokenExchangeClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * {@link JobApiClient} 的契约测试。
 *
 * <p>用 MockRestServiceServer 断言调度服务的路径、身份头与错误映射。备份接口已随拆分
 * 迁出管理端，因此这些路径不再由 {@link AdminApiClientTest} 覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class JobApiClientTest {

    private MockRestServiceServer server;

    private JobApiClient client;

    private StubTokenExchangeClient tokenExchangeClient;

    private RestClient.Builder builder;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        tokenExchangeClient = new StubTokenExchangeClient();
        client = new JobApiClient(builder.baseUrl("http://job.test").build(), tokenExchangeClient);
    }

    /**
     * 备份概览携带令牌与版本头。
     */
    @Test
    void backupSummarySendsTokenAndVersion() {
        server.expect(requestTo("http://job.test/internal/agent-tools/job/backups/summary"))
                .andExpect(header("Authorization", "Bearer derived-tk-1"))
                .andExpect(header("Accept-Version", "1"))
                .andRespond(withSuccess("{\"code\":200,\"data\":{\"enabled\":true}}",
                        MediaType.APPLICATION_JSON));

        String body = client.backupSummary("tk-1");

        assertThat(body).contains("\"enabled\":true");
        assertThat(tokenExchangeClient.calls()).containsExactly("iboot-job:[backup:record:list]");
        server.verify();
    }

    /**
     * 触发备份使用 POST。
     */
    @Test
    void triggerBackupUsesPost() {
        server.expect(requestTo("http://job.test/internal/agent-tools/job/backups"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer derived-tk-1"))
                .andRespond(withSuccess("{\"code\":200,\"data\":{\"id\":7}}", MediaType.APPLICATION_JSON));

        String body = client.triggerBackup("tk-1");

        assertThat(body).contains("\"id\":7");
        assertThat(tokenExchangeClient.calls()).containsExactly("iboot-job:[backup:record:create]");
        server.verify();
    }

    /**
     * 任务列表携带筛选与分页参数。
     */
    @Test
    void jobsSendsFilters() {
        server.expect(requestTo("http://job.test/internal/agent-tools/job/list"
                        + "?pageNum=1&pageSize=5&jobName=backup&status=1"))
                .andExpect(header("Authorization", "Bearer derived-tk-1"))
                .andRespond(withSuccess("{\"code\":200,\"data\":[]}", MediaType.APPLICATION_JSON));

        client.jobs("tk-1", "backup", 1, 1, 5);

        assertThat(tokenExchangeClient.calls()).containsExactly("iboot-job:[job:list]");
        server.verify();
    }

    /**
     * 任务日志携带任务 ID 与分页参数。
     */
    @Test
    void jobLogsSendsJobId() {
        server.expect(requestTo("http://job.test/internal/agent-tools/job/7/logs?pageNum=1&pageSize=10"))
                .andExpect(header("Authorization", "Bearer derived-tk-1"))
                .andRespond(withSuccess("{\"code\":200,\"data\":[]}", MediaType.APPLICATION_JSON));

        client.jobLogs("tk-1", 7L, 1, 10);

        assertThat(tokenExchangeClient.calls()).containsExactly("iboot-job:[job:log]");
        server.verify();
    }

    /**
     * 立即执行任务使用 POST 与 job:run。
     */
    @Test
    void runJobUsesPost() {
        server.expect(requestTo("http://job.test/internal/agent-tools/job/7/run"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer derived-tk-1"))
                .andRespond(withSuccess("{\"code\":200,\"data\":null}", MediaType.APPLICATION_JSON));

        client.runJob("tk-1", 7L);

        assertThat(tokenExchangeClient.calls()).containsExactly("iboot-job:[job:run]");
        server.verify();
    }

    /**
     * 下游 403 映射为可辨识异常。
     */
    @Test
    void mapsForbiddenToException() {
        server.expect(requestTo("http://job.test/internal/agent-tools/job/backups/summary"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.backupSummary("tk-1"))
                .isInstanceOf(AdminApiException.class)
                .hasMessage("无权访问下游接口");
    }

    /**
     * 交换失败时失败关闭，不向调度服务发起请求。
     */
    @Test
    void failsClosedWhenExchangeFails() {
        JobApiClient failing = new JobApiClient(builder.baseUrl("http://job.test").build(),
                (subject, audience, scopes) -> {
                    throw new com.iboot.kernel.security.exchange.TokenExchangeException("auth down");
                });

        assertThatThrownBy(() -> failing.backupSummary("tk-1"))
                .isInstanceOf(AdminApiException.class)
                .hasMessage("无法获取下游访问令牌");
        server.verify();
    }

    /**
     * 缺少令牌时不发起请求。
     */
    @Test
    void rejectsMissingToken() {
        assertThatThrownBy(() -> client.triggerBackup(null))
                .isInstanceOf(AdminApiException.class)
                .hasMessage("缺少登录令牌");
        server.verify();
    }
}
