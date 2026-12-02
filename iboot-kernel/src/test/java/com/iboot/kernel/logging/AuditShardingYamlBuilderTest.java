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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link AuditShardingYamlBuilder} 的 YAML 生成测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AuditShardingYamlBuilderTest {

    /**
     * 生成的 YAML 必须包含 Hikari 数据源、4 个分片、INLINE 表达式与 Snowflake 工作节点。
     */
    @Test
    void buildsShardingYaml() {
        String yaml = AuditShardingYamlBuilder.build(properties(), "jdbc:mysql://db:3306/iboot?ssl=true",
                "iboot_audit", "p'wd");

        assertThat(yaml).contains("databaseName: 'iboot_audit'");
        assertThat(yaml).contains("dataSourceClassName: 'com.zaxxer.hikari.HikariDataSource'");
        assertThat(yaml).contains("jdbcUrl: 'jdbc:mysql://db:3306/iboot?ssl=true'");
        assertThat(yaml).contains("password: 'p''wd'");
        assertThat(yaml).contains("actualDataNodes: 'ds_0.sys_operate_log_${0..3}'");
        assertThat(yaml).contains("type: CLASS_BASED");
        assertThat(yaml).contains(
                "algorithmClassName: com.iboot.kernel.logging.AuditIdShardingAlgorithm");
        assertThat(yaml).contains("shard-count: 4");
        assertThat(yaml).doesNotContain("legacy-table");
        assertThat(yaml).contains("worker-id: 7");
        assertThat(yaml).contains("type: SNOWFLAKE");
    }

    /**
     * 配置 legacy 时必须追加实际数据节点并把阈值传入算法。
     */
    @Test
    void buildsLegacyNode() {
        AuditDataSourceProperties properties = properties();
        properties.setLegacyTable("sys_operate_log_legacy");
        properties.setLegacyMaxId(1000L);

        String yaml = AuditShardingYamlBuilder.build(properties, "jdbc:mysql://db:3306/iboot",
                "iboot_audit", "secret");

        assertThat(yaml).contains("actualDataNodes: 'ds_0.sys_operate_log_${0..3},"
                + "ds_0.sys_operate_log_legacy'");
        assertThat(yaml).contains("legacy-table: sys_operate_log_legacy");
        assertThat(yaml).contains("legacy-max-id: 1000");
    }

    /**
     * 缺少工作节点标识时必须在构造 YAML 前失败。
     */
    @Test
    void rejectsMissingWorkerId() {
        AuditDataSourceProperties properties = properties();
        properties.setWorkerId(null);

        assertThatThrownBy(() -> AuditShardingYamlBuilder.build(properties, "jdbc:mysql://db:3306/iboot",
                "iboot_audit", "secret"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("worker-id");
    }

    /**
     * 缺少 URL 时必须在构造 YAML 前失败。
     */
    @Test
    void rejectsBlankUrl() {
        assertThatThrownBy(() -> AuditShardingYamlBuilder.build(properties(), " ",
                "iboot_audit", "secret"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("iboot.audit.url");
    }

    /**
     * 含换行的连接参数会改变 YAML 结构，必须被拒绝。
     */
    @Test
    void rejectsLineBreaks() {
        assertThatThrownBy(() -> AuditShardingYamlBuilder.build(properties(),
                "jdbc:mysql://db:3306/iboot\nrules:", "iboot_audit", "secret"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("换行");
    }

    private AuditDataSourceProperties properties() {
        AuditDataSourceProperties properties = new AuditDataSourceProperties();
        properties.setEnabled(true);
        properties.setWorkerId(7);
        properties.setShardCount(4);
        return properties;
    }
}
