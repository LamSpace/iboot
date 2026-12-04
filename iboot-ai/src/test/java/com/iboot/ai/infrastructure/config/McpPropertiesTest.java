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

package com.iboot.ai.infrastructure.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link McpProperties} 配置绑定测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class);

    /**
     * 默认关闭，默认值与设计一致。
     */
    @Test
    void bindsDefaults() {
        runner.run(context -> {
            McpProperties properties = context.getBean(McpProperties.class);
            assertThat(properties.isEnabled()).isFalse();
            assertThat(properties.getHealthIntervalSeconds()).isEqualTo(60);
            assertThat(properties.getConnectTimeoutSeconds()).isEqualTo(5);
            assertThat(properties.getRequestTimeoutSeconds()).isEqualTo(30);
            assertThat(properties.getMaxToolsJsonChars()).isEqualTo(262_144);
            assertThat(properties.getMaxToolDescriptionChars()).isEqualTo(2_000);
        });
    }

    /**
     * 显式配置可以覆盖默认值。
     */
    @Test
    void bindsOverrides() {
        runner.withPropertyValues(
                        "iboot.ai.mcp.enabled=true",
                        "iboot.ai.mcp.health-interval-seconds=0",
                        "iboot.ai.mcp.connect-timeout-seconds=2",
                        "iboot.ai.mcp.request-timeout-seconds=10",
                        "iboot.ai.mcp.max-tools-json-chars=1024",
                        "iboot.ai.mcp.max-tool-description-chars=100")
                .run(context -> {
                    McpProperties properties = context.getBean(McpProperties.class);
                    assertThat(properties.isEnabled()).isTrue();
                    assertThat(properties.getHealthIntervalSeconds()).isZero();
                    assertThat(properties.getConnectTimeoutSeconds()).isEqualTo(2);
                    assertThat(properties.getRequestTimeoutSeconds()).isEqualTo(10);
                    assertThat(properties.getMaxToolsJsonChars()).isEqualTo(1024);
                    assertThat(properties.getMaxToolDescriptionChars()).isEqualTo(100);
                });
    }

    /**
     * 测试配置。
     */
    @Configuration
    @EnableConfigurationProperties(McpProperties.class)
    static class TestConfiguration {
    }
}
