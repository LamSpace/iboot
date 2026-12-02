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

package com.iboot.kernel.logging;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link AuditDataSourceProvider} 的连接参数解析与失败降级测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AuditDataSourceProviderTest {

    /**
     * 显式配置优先，其次 Druid 前缀，最后通用前缀。
     */
    @Test
    void resolvesExplicitThenDruidThenPrimary() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("spring.datasource.druid.url", "jdbc:mysql://druid");
        environment.setProperty("spring.datasource.url", "jdbc:mysql://primary");

        assertThat(AuditDataSourceProvider.resolve(null, environment,
                "spring.datasource.druid.url", "spring.datasource.url"))
                .isEqualTo("jdbc:mysql://druid");
        assertThat(AuditDataSourceProvider.resolve("jdbc:mysql://explicit", environment,
                "spring.datasource.druid.url", "spring.datasource.url"))
                .isEqualTo("jdbc:mysql://explicit");
    }

    /**
     * 没有 Druid 前缀时回退到 Hikari 使用的通用前缀。
     */
    @Test
    void fallsBackToPrimaryProperties() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("spring.datasource.url", "jdbc:mysql://primary");
        environment.setProperty("spring.datasource.username", "iboot_ai");
        environment.setProperty("spring.datasource.password", "secret");

        assertThat(AuditDataSourceProvider.resolve(null, environment,
                "spring.datasource.druid.url", "spring.datasource.url"))
                .isEqualTo("jdbc:mysql://primary");
        assertThat(AuditDataSourceProvider.resolve(null, environment,
                "spring.datasource.druid.username", "spring.datasource.username"))
                .isEqualTo("iboot_ai");
        assertThat(AuditDataSourceProvider.resolve(null, environment,
                "spring.datasource.druid.password", "spring.datasource.password"))
                .isEqualTo("secret");
    }

    /**
     * 配置不完整时返回不可用的提供者，而不是让上下文启动失败。
     */
    @Test
    void returnsUnavailableProviderWhenConfigurationIsIncomplete() {
        AuditDataSourceProperties properties = new AuditDataSourceProperties();
        properties.setEnabled(true);
        properties.setWorkerId(1);

        AuditDataSourceProvider provider = AuditDataSourceProvider.create(
                properties, new MockEnvironment(), "test");

        assertThat(provider.isAvailable()).isFalse();
        assertThat(provider.getDataSource()).isNull();
        assertThat(provider.getJdbcTemplate()).isNull();
        assertThat(provider.getTable()).isEqualTo("sys_operate_log");
    }
}
