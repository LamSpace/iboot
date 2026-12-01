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

/**
 * 额度划转客户端的消费者驱动契约测试。
 *
 * <p>用系统服务契约生成的桩启动一个 HTTP 提供者，在全局事务上下文中真实调用
 * {@link HttpLeaveQuotaTransferClient}，验证客户端透传的 XID 与内部令牌被契约接受，
 * 并能解析成功响应。不启动系统服务、数据库或注册中心。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class HttpLeaveQuotaTransferContractTest {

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
     * 验证全局事务内划转能接受契约桩的成功响应。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void transferAcceptsProviderContract() throws Exception {
        RootContext.bind(XID);

        client().transfer("t-1", 1L, 2L, 2026, 1);
    }

    private HttpLeaveQuotaTransferClient client() throws Exception {
        URL stubUrl = STUBS.findStubUrl("iboot-system");
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(stubUrl.toString())
                .requestInterceptor(new SeataXidClientInterceptor());
        WorkflowLeaveQuotaProperties properties = new WorkflowLeaveQuotaProperties();
        properties.setInternalToken(INTERNAL_TOKEN);
        return new HttpLeaveQuotaTransferClient(builder.build(), properties, new ObjectMapper());
    }
}
