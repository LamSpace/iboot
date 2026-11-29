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

package com.iboot.workflow.infrastructure.quota;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iboot.workflow.application.service.quota.LeaveQuotaSnapshot;
import com.iboot.workflow.infrastructure.config.SeataXidClientInterceptor;
import com.iboot.workflow.infrastructure.config.WorkflowLeaveQuotaProperties;
import org.apache.seata.core.context.RootContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.cloud.contract.stubrunner.junit.StubRunnerExtension;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.web.client.RestClient;

import java.net.URL;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请假额度客户端的消费者驱动契约测试。
 *
 * <p>用系统服务契约生成的桩启动一个 HTTP 提供者，真实调用 {@link HttpLeaveQuotaClient}，
 * 验证客户端发送的内部令牌与全局事务标识被契约接受，并能把契约响应解析为额度快照。
 * 不启动系统服务、数据库或注册中心。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class HttpLeaveQuotaContractTest {

    private static final String XID = "127.0.0.1:8091:1";

    private static final String INTERNAL_TOKEN = "test-internal-token";

    /**
     * 从本地仓库加载系统服务的契约桩。
     */
    @RegisterExtension
    static final StubRunnerExtension STUBS = new StubRunnerExtension()
            .downloadStubs("com.iboot:iboot-system:1.0.0:stubs")
            .stubsMode(StubRunnerProperties.StubsMode.LOCAL);

    /**
     * 清理全局事务上下文。
     */
    @AfterEach
    void clearTransaction() {
        RootContext.unbind();
    }

    /**
     * 扣减额度时客户端携带契约要求的请求头，并解析契约响应。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void deductParsesQuotaFromProviderContract() throws Exception {
        RootContext.bind(XID);

        LeaveQuotaSnapshot snapshot = client().deduct("leave-1", 1L, 2026);

        assertThat(snapshot.totalCount()).isEqualTo(10);
        assertThat(snapshot.usedCount()).isEqualTo(1);
        assertThat(snapshot.frozenCount()).isZero();
        assertThat(snapshot.remainingCount()).isEqualTo(9);
    }

    /**
     * 查询额度时客户端携带内部令牌，并解析同一份契约响应结构。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void viewParsesQuotaFromProviderContract() throws Exception {
        LeaveQuotaSnapshot snapshot = client().view(1L, 2026);

        assertThat(snapshot.totalCount()).isEqualTo(10);
        assertThat(snapshot.usedCount()).isEqualTo(1);
        assertThat(snapshot.frozenCount()).isZero();
        assertThat(snapshot.remainingCount()).isEqualTo(9);
    }

    private HttpLeaveQuotaClient client() throws Exception {
        URL stubUrl = STUBS.findStubUrl("iboot-system");
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(stubUrl.toString())
                .requestInterceptor(new SeataXidClientInterceptor());
        WorkflowLeaveQuotaProperties properties = new WorkflowLeaveQuotaProperties();
        properties.setInternalToken(INTERNAL_TOKEN);
        return new HttpLeaveQuotaClient(builder.build(), properties, new ObjectMapper());
    }
}
