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

import org.apache.shardingsphere.sharding.api.sharding.standard.PreciseShardingValue;
import org.apache.shardingsphere.sharding.api.sharding.standard.RangeShardingValue;
import org.apache.shardingsphere.sharding.api.sharding.standard.StandardShardingAlgorithm;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.Properties;

/**
 * 审计日志按主键哈希分片的算法。
 *
 * <p>不能直接用 {@code id % N}：Snowflake 主键的低位是毫秒内序列，跨毫秒插入时序列归零，
 * 而时间戳与工作节点位都按 4 对齐，连续插入会集中到同一个分片。这里先用 MurmurHash3
 * finalizer 混合高低位，再对分片数取模，保证连续生成的主键仍能均匀分布。
 *
 * <p>可选的 legacy 节点用于 M3b-2 过渡：小于 {@code legacy-max-id} 的旧自增 id 路由到
 * legacy，新 Snowflake id 仍走 4 个哈希分片。未配置 legacy 时行为与纯分片形态一致。
 *
 * <p>范围查询（例如按主键区间扫描）无法从单个值推导分片，直接返回全部分片由
 * ShardingSphere 合并；审计读路径以按 id 精确查询和时间范围查询为主，范围主键很少出现。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public final class AuditIdShardingAlgorithm implements StandardShardingAlgorithm<Long> {

    /**
     * MurmurHash3 第一混合常量。
     */
    private static final long MIX_1 = 0xff51afd7ed558ccdL;

    /**
     * MurmurHash3 第二混合常量。
     */
    private static final long MIX_2 = 0xc4ceb9fe1a85ec53L;

    /**
     * 分片数；由 ShardingSphere 初始化时从 {@code shard-count} 属性注入。
     */
    private int shardCount;

    /**
     * 过渡 legacy 节点表名；为空时不启用 legacy 路由。
     */
    private String legacyTable;

    /**
     * 旧记录 id 阈值；小于该值的 id 路由 legacy。
     */
    private long legacyMaxId = 1_000_000_000_000L;

    /**
     * 读取配置的分片数与 legacy 参数。
     *
     * @param props 算法属性，包含 {@code shard-count}、可选的 {@code legacy-table}
     *              与 {@code legacy-max-id}
     * @throws IllegalArgumentException 分片数或阈值不是合法整数时抛出
     */
    @Override
    public void init(Properties props) {
        String value = props.getProperty("shard-count");
        if (value != null) {
            try {
                int configured = Integer.parseInt(value);
                if (configured > 1) {
                    this.shardCount = configured;
                }
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("分片数不是合法整数：" + value, e);
            }
        }
        String configuredLegacy = props.getProperty("legacy-table");
        if (StringUtils.hasText(configuredLegacy)) {
            this.legacyTable = configuredLegacy.trim();
        }
        String configuredMaxId = props.getProperty("legacy-max-id");
        if (configuredMaxId != null) {
            try {
                long parsed = Long.parseLong(configuredMaxId);
                if (parsed <= 0) {
                    throw new IllegalArgumentException("legacy-max-id 必须大于 0：" + parsed);
                }
                this.legacyMaxId = parsed;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("legacy-max-id 不是合法整数：" + configuredMaxId, e);
            }
        }
    }

    /**
     * 计算精确分片目标。
     *
     * @param availableTargetNames 可用的物理表名
     * @param shardingValue        含主键值的分片值
     * @return 命中的物理表名
     * @throws IllegalStateException 计算出的目标不在可用列表中时抛出
     */
    @Override
    public String doSharding(Collection<String> availableTargetNames,
                             PreciseShardingValue<Long> shardingValue) {
        String target = route(shardingValue.getLogicTableName(), shardingValue.getValue(),
                availableTargetNames.size());
        if (!availableTargetNames.contains(target)) {
            throw new IllegalStateException("审计日志分片目标不存在：" + target);
        }
        return target;
    }

    /**
     * 计算逻辑主键对应的物理表名。
     *
     * @param logicTable     逻辑表名
     * @param id             主键
     * @param availableCount 可用物理表数量，仅在未配置分片数时作为回退
     * @return 物理表名
     */
    String route(String logicTable, long id, int availableCount) {
        if (StringUtils.hasText(legacyTable) && id < legacyMaxId) {
            return legacyTable;
        }
        int count = shardCount > 0 ? shardCount : availableCount;
        return logicTable + "_" + shardIndex(id, count);
    }

    /**
     * 范围查询无法定位单个分片，返回全部目标由 ShardingSphere 合并。
     *
     * @param availableTargetNames 可用的物理表名
     * @param shardingValue        主键范围
     * @return 全部物理表名
     */
    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames,
                                         RangeShardingValue<Long> shardingValue) {
        return availableTargetNames;
    }

    /**
     * 返回算法类型标识。
     *
     * @return 算法类型
     */
    @Override
    public String getType() {
        return "AUDIT_ID";
    }

    /**
     * 对主键做雪崩混合后取模。
     *
     * @param id         主键
     * @param shardCount 分片数
     * @return 分片下标
     */
    static int shardIndex(long id, int shardCount) {
        long mixed = id;
        mixed ^= mixed >>> 33;
        mixed *= MIX_1;
        mixed ^= mixed >>> 33;
        mixed *= MIX_2;
        mixed ^= mixed >>> 33;
        return (int) Math.floorMod(mixed, (long) shardCount);
    }
}
