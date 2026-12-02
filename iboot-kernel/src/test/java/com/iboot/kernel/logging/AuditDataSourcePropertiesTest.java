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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link AuditDataSourceProperties} 的默认值与校验测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AuditDataSourcePropertiesTest {

    /**
     * 默认配置必须关闭，并使用 4 个分片与逻辑表 {@code sys_operate_log}。
     */
    @Test
    void usesSafeDefaults() {
        AuditDataSourceProperties properties = new AuditDataSourceProperties();

        assertThat(properties.isEnabled()).isFalse();
        assertThat(properties.getDatabaseName()).isEqualTo("iboot_audit");
        assertThat(properties.getTable()).isEqualTo("sys_operate_log");
        assertThat(properties.getShardCount()).isEqualTo(4);
        assertThat(properties.getWorkerId()).isNull();
        assertThat(properties.getMaximumPoolSize()).isEqualTo(5);
        assertThat(properties.getMinimumIdle()).isEqualTo(1);
        assertThat(properties.getLegacyTable()).isNull();
        assertThat(properties.getLegacyMaxId()).isEqualTo(1_000_000_000_000L);
    }

    /**
     * legacy 表名与阈值不合法时必须在启动前失败。
     */
    @Test
    void rejectsInvalidLegacySettings() {
        AuditDataSourceProperties badTable = validProperties();
        badTable.setLegacyTable("bad-name");
        assertThatThrownBy(badTable::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("legacy-table");

        AuditDataSourceProperties badThreshold = validProperties();
        badThreshold.setLegacyMaxId(0);
        assertThatThrownBy(badThreshold::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("legacy-max-id");
    }

    /**
     * 启用时必须显式配置工作节点标识。
     */
    @Test
    void rejectsMissingWorkerId() {
        AuditDataSourceProperties properties = validProperties();
        properties.setWorkerId(null);

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("worker-id");
    }

    /**
     * 工作节点标识必须落在 Snowflake 的 10 位范围内。
     */
    @Test
    void rejectsWorkerIdOutOfRange() {
        AuditDataSourceProperties low = validProperties();
        low.setWorkerId(-1);
        assertThatThrownBy(low::validate).hasMessageContaining("worker-id");

        AuditDataSourceProperties high = validProperties();
        high.setWorkerId(1024);
        assertThatThrownBy(high::validate).hasMessageContaining("worker-id");
    }

    /**
     * 分片数必须至少为 2，且不超过 64。
     */
    @Test
    void rejectsShardCountOutOfRange() {
        AuditDataSourceProperties low = validProperties();
        low.setShardCount(1);
        assertThatThrownBy(low::validate).hasMessageContaining("shard-count");

        AuditDataSourceProperties high = validProperties();
        high.setShardCount(65);
        assertThatThrownBy(high::validate).hasMessageContaining("shard-count");
    }

    /**
     * 库名与表名必须是合法标识符。
     */
    @Test
    void rejectsInvalidIdentifiers() {
        AuditDataSourceProperties badDatabase = validProperties();
        badDatabase.setDatabaseName("iboot;drop");
        assertThatThrownBy(badDatabase::validate).hasMessageContaining("database-name");

        AuditDataSourceProperties badTable = validProperties();
        badTable.setTable("sys_operate_log;drop");
        assertThatThrownBy(badTable::validate).hasMessageContaining("table");
    }

    /**
     * 合法配置必须通过校验。
     */
    @Test
    void acceptsValidConfiguration() {
        assertThatCode(validProperties()::validate).doesNotThrowAnyException();
    }

    private AuditDataSourceProperties validProperties() {
        AuditDataSourceProperties properties = new AuditDataSourceProperties();
        properties.setEnabled(true);
        properties.setWorkerId(1);
        properties.setShardCount(4);
        return properties;
    }
}
