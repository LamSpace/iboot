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
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * {@link WorkflowApiClient} 的契约测试。
 *
 * <p>断言审批服务内部路径、受众、scope 与写请求体。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class WorkflowApiClientTest {

    private MockRestServiceServer server;

    private WorkflowApiClient client;

    private StubTokenExchangeClient tokenExchangeClient;

    private RestClient.Builder builder;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        tokenExchangeClient = new StubTokenExchangeClient();
        client = new WorkflowApiClient(builder.baseUrl("http://workflow.test").build(), tokenExchangeClient);
    }

    /**
     * 待办携带分页参数与派生令牌。
     */
    @Test
    void todoSendsPaging() {
        server.expect(requestTo("http://workflow.test/internal/agent-tools/approval/todo?pageNum=1&pageSize=10"))
                .andExpect(header("Authorization", "Bearer derived-tk-1"))
                .andExpect(header("Accept-Version", "1"))
                .andRespond(withSuccess("{\"code\":200,\"data\":[]}", MediaType.APPLICATION_JSON));

        String body = client.todo("tk-1", 1, 10);

        assertThat(body).contains("\"code\":200");
        assertThat(tokenExchangeClient.calls()).containsExactly("iboot-workflow:[approval:approve]");
        server.verify();
    }

    /**
     * 详情使用申请 ID。
     */
    @Test
    void detailUsesId() {
        server.expect(requestTo("http://workflow.test/internal/agent-tools/approval/10"))
                .andExpect(header("Authorization", "Bearer derived-tk-1"))
                .andRespond(withSuccess("{\"code\":200,\"data\":{}}", MediaType.APPLICATION_JSON));

        client.detail("tk-1", 10L);

        assertThat(tokenExchangeClient.calls()).containsExactly("iboot-workflow:[approval:approve]");
        server.verify();
    }

    /**
     * 通过使用 POST 与意见体。
     */
    @Test
    void approveUsesPost() {
        server.expect(requestTo("http://workflow.test/internal/agent-tools/approval/10/approve"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"comment\":\"同意\"}"))
                .andExpect(header("Authorization", "Bearer derived-tk-1"))
                .andRespond(withSuccess("{\"code\":200}", MediaType.APPLICATION_JSON));

        client.approve("tk-1", 10L, "同意");

        assertThat(tokenExchangeClient.calls()).containsExactly("iboot-workflow:[approval:approve]");
        server.verify();
    }

    /**
     * 驳回使用 POST 与原因体。
     */
    @Test
    void rejectUsesPost() {
        server.expect(requestTo("http://workflow.test/internal/agent-tools/approval/10/reject"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"comment\":\"材料不全\"}"))
                .andRespond(withSuccess("{\"code\":200}", MediaType.APPLICATION_JSON));

        client.reject("tk-1", 10L, "材料不全");

        server.verify();
    }

    /**
     * 下游 403 映射为可辨识异常。
     */
    @Test
    void mapsForbiddenToException() {
        server.expect(requestTo("http://workflow.test/internal/agent-tools/approval/todo?pageNum=1&pageSize=10"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.todo("tk-1", 1, 10))
                .isInstanceOf(AdminApiException.class)
                .hasMessage("无权访问下游接口");
    }

    /**
     * 缺少令牌时不发起请求。
     */
    @Test
    void rejectsMissingToken() {
        assertThatThrownBy(() -> client.todo(null, 1, 10))
                .isInstanceOf(AdminApiException.class)
                .hasMessage("缺少登录令牌");
        server.verify();
    }
}
