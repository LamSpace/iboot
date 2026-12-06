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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 令牌交换客户端登记的语义测试。
 *
 * <p>覆盖「有密钥才登记」「注册为机密客户端」「密钥不落日志」三类行为；
 * 交换协议本身由 provider 测试覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@ExtendWith(OutputCaptureExtension.class)
class AuthorizationServerConfigTokenExchangeClientTest {

    private final AuthorizationServerConfig config = new AuthorizationServerConfig();

    /**
     * 验证只登记配置了密钥的交换客户端。
     */
    @Test
    @DisplayName("仅登记配置了密钥的交换客户端")
    void registersOnlyClientsWithSecret() {
        AuthServerProperties properties = propertiesWithSecret("iboot-ai", "s3cr3t-ai");
        properties.getTokenExchange().getClients().put("iboot-file", new AuthServerProperties.ExchangeClient());

        RegisteredClientRepository repository = config.registeredClientRepository(
                properties, new BCryptPasswordEncoder());

        RegisteredClient ai = repository.findByClientId("iboot-ai");
        assertThat(ai).isNotNull();
        assertThat(ai.getAuthorizationGrantTypes()).containsExactly(AuthorizationGrantType.TOKEN_EXCHANGE);
        assertThat(ai.getClientAuthenticationMethods())
                .containsExactly(ClientAuthenticationMethod.CLIENT_SECRET_BASIC);
        assertThat(ai.getClientSecret()).isNotEqualTo("s3cr3t-ai");
        assertThat(repository.findByClientId("iboot-file")).isNull();
        assertThat(repository.findByClientId(properties.getClientId())).isNotNull();
        assertThat(repository.findByClientId(properties.getCliClientId())).isNotNull();
    }

    /**
     * 验证服务主体客户端登记为 client_credentials，并保留同一客户端的交换授权。
     */
    @Test
    @DisplayName("服务主体客户端同时保留交换与客户端凭证授权")
    void registersServiceClientWithClientCredentials() {
        AuthServerProperties properties = propertiesWithSecret("iboot-job", "s3cr3t-job");
        AuthServerProperties.ServiceClient serviceClient = new AuthServerProperties.ServiceClient();
        serviceClient.setSecret("s3cr3t-job");
        serviceClient.setAudiences(List.of("iboot-ai"));
        serviceClient.setScopes(List.of("ai:agent:use", "job:log"));
        serviceClient.setTokenMinutes(3L);
        properties.getTokenExchange().getServiceClients().put("iboot-job", serviceClient);

        RegisteredClientRepository repository = config.registeredClientRepository(
                properties, new BCryptPasswordEncoder());
        RegisteredClient client = repository.findByClientId("iboot-job");

        assertThat(client).isNotNull();
        assertThat(client.getAuthorizationGrantTypes())
                .contains(AuthorizationGrantType.TOKEN_EXCHANGE,
                        AuthorizationGrantType.CLIENT_CREDENTIALS)
                .doesNotContain(AuthorizationGrantType.REFRESH_TOKEN);
        assertThat(client.getScopes()).contains("ai:agent:use", "job:log");
        assertThat(client.getTokenSettings().getAccessTokenTimeToLive()).isEqualTo(Duration.ofMinutes(3));
        assertThat(client.getClientAuthenticationMethods())
                .containsExactly(ClientAuthenticationMethod.CLIENT_SECRET_BASIC);
    }

    /**
     * 验证未配置密钥的服务客户端不登记。
     */
    @Test
    @DisplayName("未配置密钥的服务主体客户端不登记")
    void skipsServiceClientWithoutSecret() {
        AuthServerProperties properties = new AuthServerProperties();
        AuthServerProperties.ServiceClient serviceClient = new AuthServerProperties.ServiceClient();
        serviceClient.setAudiences(List.of("iboot-ai"));
        properties.getTokenExchange().getServiceClients().put("iboot-job", serviceClient);

        RegisteredClientRepository repository = config.registeredClientRepository(
                properties, new BCryptPasswordEncoder());

        assertThat(repository.findByClientId("iboot-job")).isNull();
    }

    /**
     * 验证登记日志只包含客户端标识与受众，不包含密钥。
     *
     * @param output 捕获的标准输出与日志
     */
    @Test
    @DisplayName("登记日志不泄露客户端密钥")
    void registrationLogDoesNotLeakSecret(CapturedOutput output) {
        config.registeredClientRepository(propertiesWithSecret("iboot-ai", "s3cr3t-ai"),
                new BCryptPasswordEncoder());

        assertThat(output.getAll()).contains("已登记令牌交换客户端 iboot-ai");
        assertThat(output.getAll()).doesNotContain("s3cr3t-ai");
    }

    /**
     * 构造包含一个交换客户端的配置。
     *
     * @param clientId 客户端标识
     * @param secret 客户端密钥
     * @return 配置对象
     */
    private AuthServerProperties propertiesWithSecret(String clientId, String secret) {
        AuthServerProperties properties = new AuthServerProperties();
        AuthServerProperties.ExchangeClient client = new AuthServerProperties.ExchangeClient();
        client.setSecret(secret);
        client.setAudiences(List.of("iboot-system"));
        properties.getTokenExchange().getClients().put(clientId, client);
        return properties;
    }
}
