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

package com.iboot.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.contract.stubrunner.spring.AutoConfigureStubRunner;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * 网关的消费者驱动契约测试。
 *
 * <p>把系统服务的契约桩注册为 {@code iboot-system} 的服务实例，经 {@code lb://}
 * 路由访问 {@code /api/auth/scope}，验证网关的路径转发、版本头透传与 CloudEvents 响应信封。
 * 不启动 Nacos、Sentinel 或真实后端。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "server.ssl.enabled=false",
                "spring.cloud.nacos.discovery.enabled=false",
                "spring.cloud.nacos.config.enabled=false",
                "spring.cloud.sentinel.eager=false",
                "spring.cloud.sentinel.datasource.flow.nacos.data-id=",
                "spring.cloud.contract.stubrunner.cloud.enabled=true",
                "IBOOT_AUTH_URI=lb://iboot-auth",
                "IBOOT_SYSTEM_URI=lb://iboot-system"
        })
@AutoConfigureStubRunner(ids = {
        "com.iboot:iboot-auth:1.0.0:stubs",
        "com.iboot:iboot-system:1.0.0:stubs"
}, stubsMode = StubRunnerProperties.StubsMode.LOCAL)
class GatewayContractTest {

    @Value("${local.server.port}")
    private int port;

    /**
     * 认证路径经网关转发到认证服务契约桩，认证路由与响应信封保持完整。
     */
    @Test
    void routesLogoutToAuthContractStub() {
        WebTestClient client = client();

        client.post().uri("/api/auth/logout")
                .header("Accept-Version", "1")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.code").isEqualTo(200)
                .jsonPath("$.data.message").isEqualTo("登出成功");
    }

    /**
     * 系统域路径经网关转发到系统服务契约桩，响应信封保持完整。
     */
    @Test
    void routesScopeToSystemContractStub() {
        WebTestClient client = client();

        client.get().uri("/api/auth/scope")
                .header("Accept-Version", "1")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data.data.userId").isEqualTo(101)
                .jsonPath("$.data.data.username").isEqualTo("rag_dept");
    }

    private WebTestClient client() {
        return WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
    }
}
