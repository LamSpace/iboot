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

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;

/**
 * 令牌交换客户端的自动配置。
 *
 * <p>优先复用宿主服务已有的负载均衡构建器（Bean 名 {@code loadBalancedRestClientBuilder}），
 * 从而沿用服务发现与 {@code iboot} SSL bundle；没有该构建器时回退到普通客户端，只用于测试
 * 切片。客户端默认关闭，调用时失败关闭。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@AutoConfiguration
@EnableConfigurationProperties(TokenExchangeProperties.class)
public class TokenExchangeAutoConfiguration {

    /**
     * 创建令牌交换客户端。
     *
     * @param properties 交换配置
     * @param builders 宿主提供的负载均衡构建器
     * @param environment 环境变量，用于回退到服务名
     * @return 令牌交换客户端
     */
    @Bean
    @ConditionalOnMissingBean(TokenExchangeClient.class)
    public TokenExchangeClient tokenExchangeClient(
            TokenExchangeProperties properties,
            @Qualifier("loadBalancedRestClientBuilder") ObjectProvider<RestClient.Builder> builders,
            Environment environment) {
        RestClient.Builder builder = builders.getIfAvailable(RestClient::builder);
        String clientId = properties.getClientId();
        if (clientId == null || clientId.isBlank()) {
            clientId = environment.getProperty("spring.application.name", "");
        }
        return new RestTokenExchangeClient(builder.baseUrl(properties.getAuthBaseUrl()).build(),
                properties, clientId);
    }

    /**
     * 创建服务令牌客户端。
     *
     * <p>复用宿主提供的负载均衡构建器与客户端配置；宿主可注册自己的 Bean 覆盖默认实现。
     *
     * @param properties 客户端配置
     * @param builders 宿主提供的负载均衡构建器
     * @param environment 环境变量，用于回退到服务名
     * @return 服务令牌客户端
     */
    @Bean
    @ConditionalOnMissingBean(ServiceTokenClient.class)
    public ServiceTokenClient serviceTokenClient(
            TokenExchangeProperties properties,
            @Qualifier("loadBalancedRestClientBuilder") ObjectProvider<RestClient.Builder> builders,
            Environment environment) {
        RestClient.Builder builder = builders.getIfAvailable(RestClient::builder);
        String clientId = properties.getClientId();
        if (clientId == null || clientId.isBlank()) {
            clientId = environment.getProperty("spring.application.name", "");
        }
        return new RestServiceTokenClient(builder.baseUrl(properties.getAuthBaseUrl()).build(),
                properties, clientId);
    }
}
