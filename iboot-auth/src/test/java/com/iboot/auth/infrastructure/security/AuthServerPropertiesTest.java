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

package com.iboot.auth.infrastructure.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 授权服务器配置默认值的测试。
 *
 * <p>服务主体配置默认短有效期与空集合，避免未显式配置时意外扩大权限或有效期。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AuthServerPropertiesTest {

    /**
     * 服务主体默认 5 分钟有效期，scope 与受众为空。
     */
    @Test
    void serviceClientHasSafeDefaults() {
        AuthServerProperties.ServiceClient client = new AuthServerProperties.ServiceClient();

        assertThat(client.getTokenMinutes()).isEqualTo(5L);
        assertThat(client.getScopes()).isEmpty();
        assertThat(client.getAudiences()).isEmpty();
        assertThat(client.getSecret()).isNull();
    }

    /**
     * 交换客户端默认不允许服务令牌作为主体。
     */
    @Test
    void exchangeClientRejectsServiceSubjectByDefault() {
        AuthServerProperties.ExchangeClient client = new AuthServerProperties.ExchangeClient();

        assertThat(client.isAllowServiceSubject()).isFalse();
        assertThat(client.isAllowDerivedSubject()).isFalse();
    }

    /**
     * 客户端类型默认映射门户、CLI 与预留的小程序客户端。
     */
    @Test
    void clientTypesHaveDefaultMapping() {
        AuthServerProperties properties = new AuthServerProperties();

        assertThat(properties.clientTypeOf("iboot-portal")).isEqualTo("web");
        assertThat(properties.clientTypeOf("iboot-cli")).isEqualTo("cli");
        assertThat(properties.clientTypeOf("iboot-miniapp")).isEqualTo("miniapp");
    }

    /**
     * 未知客户端回退为清洗后的客户端标识，非法字符归一为 other。
     */
    @Test
    void unknownClientFallsBackToSanitizedClientId() {
        AuthServerProperties properties = new AuthServerProperties();

        assertThat(properties.clientTypeOf("custom-cli_1")).isEqualTo("custom-cli_1");
        assertThat(properties.clientTypeOf("bad client")).isEqualTo("other");
        assertThat(properties.clientTypeOf("bad:client")).isEqualTo("other");
        assertThat(properties.clientTypeOf(null)).isEqualTo("other");
        assertThat(properties.clientTypeOf("bad".repeat(20))).isEqualTo("other");
    }

    /**
     * 覆盖客户端类型映射后按新映射解析。
     */
    @Test
    void clientTypesCanBeOverridden() {
        AuthServerProperties properties = new AuthServerProperties();
        properties.getClientTypes().put("iboot-portal", "browser");
        properties.getClientTypes().put("iboot-custom", "custom_type");

        assertThat(properties.clientTypeOf("iboot-portal")).isEqualTo("browser");
        assertThat(properties.clientTypeOf("iboot-custom")).isEqualTo("custom_type");
    }
}
