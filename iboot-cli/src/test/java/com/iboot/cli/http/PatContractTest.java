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

package com.iboot.cli.http;

import com.iboot.cli.config.Context;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.cloud.contract.stubrunner.junit.StubRunnerExtension;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;

import java.net.URL;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 个人访问令牌 CLI 客户端的消费者驱动契约测试。
 *
 * <p>从本地仓库加载 auth 的 PAT 契约桩，用真实 {@link GatewayClient} 执行签发、列表与撤销，
 * 验证 CLI 对响应信封与字段的解析。不启动 auth 服务、数据库或 Redis。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class PatContractTest {

    /**
     * 从本地仓库加载 auth 的契约桩。
     */
    @RegisterExtension
    static final StubRunnerExtension STUBS = new StubRunnerExtension()
            .downloadStubs("com.iboot:iboot-auth:1.0.0:stubs")
            .stubsMode(StubRunnerProperties.StubsMode.LOCAL);

    /**
     * 验证 CLI 通过契约桩完成 PAT 签发、列表与撤销。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void createsListsAndRevokesTokenFromProviderContract() throws Exception {
        GatewayClient client = client();

        ApiResponse created = client.post("/api/auth/tokens",
                "{\"name\":\"ci\",\"expiresDays\":30,\"scopes\":[\"user:list\"]}");
        assertThat(created.success()).isTrue();
        assertThat(created.data().path("id").asLong()).isEqualTo(42L);
        assertThat(created.data().path("token").asText()).isEqualTo("jwt-token");

        ApiResponse listed = client.get("/api/auth/tokens", Map.of());
        assertThat(listed.success()).isTrue();
        assertThat(listed.data().isArray()).isTrue();
        assertThat(listed.data().get(0).path("status").asText()).isEqualTo("ACTIVE");

        ApiResponse revoked = client.delete("/api/auth/tokens/42");
        assertThat(revoked.success()).isTrue();
        assertThat(revoked.message()).isEqualTo("撤销成功");
    }

    private GatewayClient client() throws Exception {
        URL stubUrl = STUBS.findStubUrl("iboot-auth");
        Context context = new Context("test", stubUrl.toString(), stubUrl.toString(),
                "iboot-cli", "http://127.0.0.1:8765/callback");
        return new GatewayClient(context, () -> "test-token");
    }
}
