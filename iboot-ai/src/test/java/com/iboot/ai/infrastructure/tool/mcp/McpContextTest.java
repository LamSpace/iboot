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

package com.iboot.ai.infrastructure.tool.mcp;

import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.config.McpProperties;
import com.iboot.ai.infrastructure.persistence.AiMcpServerRepository;
import com.iboot.ai.infrastructure.tool.AgentToolRegistry;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * MCP 注册表的 Spring 上下文测试。
 *
 * <p>验证启用 MCP 时注册表可装配、启动加载与定时检查配置可解析。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class McpContextTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class)
            .withPropertyValues("iboot.ai.mcp.enabled=true",
                    "iboot.ai.mcp.health-interval-seconds=3600");

    /**
     * 启用 MCP 时上下文启动成功。
     */
    @Test
    void startsWithMcpEnabled() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(McpServerRegistry.class);
        });
    }

    /**
     * 测试配置。
     */
    @Configuration
    @EnableScheduling
    @EnableConfigurationProperties(McpProperties.class)
    static class TestConfiguration {

        @Bean
        AiMcpServerRepository repository() {
            return mock(AiMcpServerRepository.class);
        }

        @Bean
        AgentToolRegistry tools() {
            return new AgentToolRegistry(List.of());
        }

        @Bean
        McpClientFactory factory() {
            return (server, token) -> {
                throw new IllegalStateException("not used");
            };
        }

        @Bean
        ToolResultTrimmer trimmer() {
            return new ToolResultTrimmer(new AiProperties());
        }

        @Bean
        McpServerRegistry registry(AiMcpServerRepository repository, AgentToolRegistry tools,
                                   McpClientFactory factory, McpProperties properties,
                                   ToolResultTrimmer trimmer, Environment environment) {
            return new McpServerRegistry(repository, tools, factory, properties, trimmer, environment);
        }
    }
}
