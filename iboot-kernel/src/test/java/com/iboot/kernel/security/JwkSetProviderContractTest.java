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

package com.iboot.kernel.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.cloud.contract.stubrunner.junit.StubRunnerExtension;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.web.client.RestClient;

import java.net.URL;
import java.security.PublicKey;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 公钥集客户端的消费者驱动契约测试。
 *
 * <p>从本地仓库加载 auth 的 JWKS 契约桩，用真实 {@link JwkSetProvider} 解析固定 {@code kid}
 * 对应的公钥。不启动授权服务器、数据库或 Redis。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class JwkSetProviderContractTest {

    /**
     * 从本地仓库加载 auth 的契约桩。
     */
    @RegisterExtension
    static final StubRunnerExtension STUBS = new StubRunnerExtension()
            .downloadStubs("com.iboot:iboot-auth:1.0.0:stubs")
            .stubsMode(StubRunnerProperties.StubsMode.LOCAL);

    /**
     * 验证客户端从契约桩解析出固定 kid 的公钥。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void resolvesKeyFromProviderContract() throws Exception {
        URL stubUrl = STUBS.findStubUrl("iboot-auth");
        JwkSetProvider provider = new JwkSetProvider(
                stubUrl + "/oauth2/jwks", RestClient.builder().build(), 0L);

        PublicKey key = provider.resolve("test-kid");

        assertThat(key).isNotNull();
        assertThat(provider.size()).isEqualTo(1);
    }
}
