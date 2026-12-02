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

import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link AuditIdShardingAlgorithm} 的分片分布测试。
 *
 * <p>重点防止直接使用 {@code id % N}：Snowflake 主键在跨毫秒、序列归零时低位相同，
 * 连续插入会落到同一分片。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AuditIdShardingAlgorithmTest {

    /**
     * 每个毫秒只生成一条（序列为 0）时，100 个连续时间戳仍应覆盖 4 个分片。
     */
    @Test
    void distributesAcrossShardsWhenSequenceResetsEachMillisecond() {
        long epochMillis = 1_700_000_000_000L;
        Set<Integer> indices = new HashSet<>();
        for (int offset = 0; offset < 100; offset++) {
            long id = ((epochMillis + offset) << 22) | (1L << 12);
            indices.add(AuditIdShardingAlgorithm.shardIndex(id, 4));
        }

        assertThat(indices).containsExactlyInAnyOrder(0, 1, 2, 3);
    }

    /**
     * 连续主键的分布应接近均匀，而不是集中到单个分片。
     */
    @Test
    void distributesConsecutiveIdsEvenly() {
        long base = 1_700_000_000_000L << 22;
        int[] counts = new int[4];
        for (int i = 0; i < 1000; i++) {
            counts[AuditIdShardingAlgorithm.shardIndex(base + i, 4)]++;
        }

        assertThat(java.util.Arrays.stream(counts).boxed().toList())
                .allSatisfy(count -> assertThat(count).isBetween(200, 300));
    }

    /**
     * 分片下标必须落在合法范围内。
     */
    @Test
    void alwaysReturnsValidIndex() {
        for (int i = 0; i < 100; i++) {
            assertThat(AuditIdShardingAlgorithm.shardIndex(i, 4)).isBetween(0, 3);
        }
    }

    /**
     * 初始化时读取分片数；非法值必须显式失败。
     */
    @Test
    void readsShardCountFromProperties() {
        AuditIdShardingAlgorithm algorithm = new AuditIdShardingAlgorithm();
        Properties properties = new Properties();
        properties.setProperty("shard-count", "8");
        algorithm.init(properties);

        Properties invalid = new Properties();
        invalid.setProperty("shard-count", "not-a-number");
        assertThatThrownBy(() -> algorithm.init(invalid))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分片数");
    }

    /**
     * 旧 id 命中 legacy，阈值边界与新 id 走哈希分片。
     */
    @Test
    void routesLegacyAndNewIds() {
        AuditIdShardingAlgorithm algorithm = new AuditIdShardingAlgorithm();
        Properties properties = new Properties();
        properties.setProperty("shard-count", "4");
        properties.setProperty("legacy-table", "sys_operate_log_legacy");
        properties.setProperty("legacy-max-id", "1000");
        algorithm.init(properties);

        assertThat(algorithm.route("sys_operate_log", 999, 4))
                .isEqualTo("sys_operate_log_legacy");
        assertThat(algorithm.route("sys_operate_log", 1000, 4))
                .isEqualTo("sys_operate_log_" + AuditIdShardingAlgorithm.shardIndex(1000, 4));
    }

    /**
     * 未配置 legacy 时所有 id 都走哈希分片。
     */
    @Test
    void routesAllIdsWhenLegacyIsAbsent() {
        AuditIdShardingAlgorithm algorithm = new AuditIdShardingAlgorithm();
        Properties properties = new Properties();
        properties.setProperty("shard-count", "4");
        algorithm.init(properties);

        assertThat(algorithm.route("sys_operate_log", 1, 4))
                .isEqualTo("sys_operate_log_" + AuditIdShardingAlgorithm.shardIndex(1, 4));
    }

    /**
     * 非法的 legacy 阈值必须显式失败。
     */
    @Test
    void rejectsInvalidLegacyThreshold() {
        AuditIdShardingAlgorithm algorithm = new AuditIdShardingAlgorithm();
        Properties properties = new Properties();
        properties.setProperty("legacy-max-id", "0");
        assertThatThrownBy(() -> algorithm.init(properties))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("legacy-max-id");
    }
}
