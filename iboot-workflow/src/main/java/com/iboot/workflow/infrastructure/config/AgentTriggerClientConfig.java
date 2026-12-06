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

package com.iboot.workflow.infrastructure.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 审批服务声明式触发客户端配置。
 *
 * <p>触发调用使用独立的短超时客户端，避免 AI 服务异常时拖慢审批请求；请求本身在虚拟线程中
 * 异步发送，审批线程不等待响应。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Configuration
public class AgentTriggerClientConfig {

    /**
     * 创建触发客户端。
     *
     * @param builder    负载均衡构建器
     * @param properties 触发配置
     * @param sslBundles SSL bundle
     * @return 触发客户端
     */
    @Bean("agentTriggerRestClient")
    public RestClient agentTriggerRestClient(
            @Qualifier("loadBalancedRestClientBuilder") final RestClient.Builder builder,
            final AgentTriggerProperties properties,
            final SslBundles sslBundles) {
        HttpClientSettings settings = HttpClientSettings.ofSslBundle(sslBundles.getBundle("iboot"))
                .withConnectTimeout(Duration.ofMillis(500))
                .withReadTimeout(Duration.ofSeconds(2));
        return builder.clone()
                .baseUrl(properties.getAiBaseUrl())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .build();
    }

    /**
     * 创建触发发送执行器。
     *
     * @return 虚拟线程执行器
     */
    @Bean(name = "agentTriggerExecutor", destroyMethod = "close")
    public ExecutorService agentTriggerExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
