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

package com.iboot.kernel.security.exchange;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 令牌交换自动配置的测试切片语义。
 *
 * <p>默认配置下 Bean 存在但调用即失败关闭，不会发起网络请求；显式启用并配置密钥后
 * 使用负载均衡客户端。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class TokenExchangeAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TokenExchangeAutoConfiguration.class));

    /**
     * 默认配置：客户端 Bean 存在，但交换失败关闭。
     */
    @Test
    @DisplayName("默认关闭时交换失败关闭")
    void disabledByDefault() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(TokenExchangeClient.class);
            assertThat(context).hasSingleBean(ServiceTokenClient.class);
            TokenExchangeClient client = context.getBean(TokenExchangeClient.class);
            assertThatThrownBy(() -> client.exchange("subject", "iboot-system", Set.of()))
                    .isInstanceOf(TokenExchangeException.class)
                    .hasMessageContaining("未启用");
            ServiceTokenClient serviceClient = context.getBean(ServiceTokenClient.class);
            assertThatThrownBy(() -> serviceClient.token("iboot-ai", Set.of()))
                    .isInstanceOf(ServiceTokenException.class)
                    .hasMessageContaining("未启用");
        });
    }

    /**
     * 启用并配置密钥后创建可用客户端。
     */
    @Test
    @DisplayName("启用后创建交换客户端")
    void enabledCreatesClient() {
        runner.withPropertyValues(
                        "iboot.security.token-exchange.enabled=true",
                        "iboot.security.token-exchange.client-secret=secret",
                        "spring.application.name=iboot-ai")
                .run(context -> {
                    assertThat(context).hasSingleBean(TokenExchangeClient.class);
                    assertThat(context.getBean(TokenExchangeClient.class))
                            .isInstanceOf(RestTokenExchangeClient.class);
                    assertThat(context).hasSingleBean(ServiceTokenClient.class);
                    assertThat(context.getBean(ServiceTokenClient.class))
                            .isInstanceOf(RestServiceTokenClient.class);
                    assertThat(context.getBean(TokenExchangeProperties.class).isEnabled()).isTrue();
                });
    }
}
