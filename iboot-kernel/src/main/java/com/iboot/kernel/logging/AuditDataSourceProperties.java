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

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.util.regex.Pattern;

/**
 * 审计分片数据源配置。
 *
 * <p>默认关闭；关闭时内核继续使用宿主主数据源写入审计表，行为与引入分片前一致。
 * 启用时由 {@link AuditDataSourceProvider} 用这里的参数构造 ShardingSphere-JDBC 数据源。
 * URL、账号与口令未显式配置时由提供者从主数据源回退解析，因此各服务通常只需要打开开关
 * 并指定唯一的工作节点标识。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@ConfigurationProperties(prefix = "iboot.audit")
public class AuditDataSourceProperties {

    /**
     * 允许的分片数上限；超过该值时应先拆分数据源，而不是继续增加物理表。
     */
    private static final int MAX_SHARD_COUNT = 64;

    /**
     * ShardingSphere Snowflake 工作节点标识的最大值（10 位）。
     */
    private static final int MAX_WORKER_ID = 1023;

    /**
     * 数据库名与表名允许的标识符格式。
     */
    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("^[A-Za-z0-9_]+$");

    /**
     * 是否启用审计分片数据源；默认关闭。
     */
    private boolean enabled;

    /**
     * 审计数据源 JDBC URL；为空时从主数据源回退。
     */
    private String url;

    /**
     * 审计数据源账号；为空时从主数据源回退。
     */
    private String username;

    /**
     * 审计数据源口令；为空时从主数据源回退。
     */
    private String password;

    /**
     * ShardingSphere 逻辑库名，不是物理数据库名。
     */
    private String databaseName = "iboot_audit";

    /**
     * 逻辑表名；物理分片按 {@code <table>_0..N-1} 命名。
     */
    private String table = "sys_operate_log";

    /**
     * 物理分片数量。
     */
    private int shardCount = 4;

    /**
     * Snowflake 工作节点标识；启用时必填，且每个实例必须唯一。
     */
    private Integer workerId;

    /**
     * 审计连接池最大连接数。
     */
    private int maximumPoolSize = 5;

    /**
     * 审计连接池最小空闲连接数。
     */
    private int minimumIdle = 1;

    /**
     * 过渡 legacy 节点表名；为空时不追加 legacy 节点。
     */
    private String legacyTable;

    /**
     * 旧记录 id 阈值；小于该值的 id 路由 legacy 节点。
     */
    private long legacyMaxId = 1_000_000_000_000L;

    /**
     * 校验启用分片数据源所需的参数。
     *
     * @throws IllegalStateException 任一参数缺失或不合法时抛出，消息指出具体字段
     */
    public void validate() {
        if (workerId == null) {
            throw new IllegalStateException("iboot.audit.worker-id 在启用审计分片数据源时必须配置");
        }
        if (workerId < 0 || workerId > MAX_WORKER_ID) {
            throw new IllegalStateException(
                    "iboot.audit.worker-id 必须在 0.." + MAX_WORKER_ID + " 之间：" + workerId);
        }
        if (shardCount < 2 || shardCount > MAX_SHARD_COUNT) {
            throw new IllegalStateException(
                    "iboot.audit.shard-count 必须在 2.." + MAX_SHARD_COUNT + " 之间：" + shardCount);
        }
        requireIdentifier(databaseName, "iboot.audit.database-name");
        requireIdentifier(table, "iboot.audit.table");
        if (StringUtils.hasText(legacyTable)) {
            requireIdentifier(legacyTable, "iboot.audit.legacy-table");
        }
        if (legacyMaxId <= 0) {
            throw new IllegalStateException("iboot.audit.legacy-max-id 必须大于 0：" + legacyMaxId);
        }
        if (maximumPoolSize < 1) {
            throw new IllegalStateException("iboot.audit.maximum-pool-size 必须大于 0");
        }
        if (minimumIdle < 0 || minimumIdle > maximumPoolSize) {
            throw new IllegalStateException(
                    "iboot.audit.minimum-idle 必须在 0..maximum-pool-size 之间");
        }
    }

    private static void requireIdentifier(String value, String property) {
        if (!StringUtils.hasText(value) || !IDENTIFIER_PATTERN.matcher(value).matches()) {
            throw new IllegalStateException(property + " 必须是合法的标识符：" + value);
        }
    }

    /**
     * 返回是否启用审计分片数据源。
     *
     * @return 启用时为 {@code true}
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 设置是否启用审计分片数据源。
     *
     * @param enabled 是否启用
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * 返回审计数据源 JDBC URL。
     *
     * @return JDBC URL，可为 {@code null}
     */
    public String getUrl() {
        return url;
    }

    /**
     * 设置审计数据源 JDBC URL。
     *
     * @param url JDBC URL
     */
    public void setUrl(String url) {
        this.url = url;
    }

    /**
     * 返回审计数据源账号。
     *
     * @return 账号，可为 {@code null}
     */
    public String getUsername() {
        return username;
    }

    /**
     * 设置审计数据源账号。
     *
     * @param username 账号
     */
    public void setUsername(String username) {
        this.username = username;
    }

    /**
     * 返回审计数据源口令。
     *
     * @return 口令，可为 {@code null}
     */
    public String getPassword() {
        return password;
    }

    /**
     * 设置审计数据源口令。
     *
     * @param password 口令
     */
    public void setPassword(String password) {
        this.password = password;
    }

    /**
     * 返回 ShardingSphere 逻辑库名。
     *
     * @return 逻辑库名
     */
    public String getDatabaseName() {
        return databaseName;
    }

    /**
     * 设置 ShardingSphere 逻辑库名。
     *
     * @param databaseName 逻辑库名
     */
    public void setDatabaseName(String databaseName) {
        this.databaseName = databaseName;
    }

    /**
     * 返回逻辑表名。
     *
     * @return 逻辑表名
     */
    public String getTable() {
        return table;
    }

    /**
     * 设置逻辑表名。
     *
     * @param table 逻辑表名
     */
    public void setTable(String table) {
        this.table = table;
    }

    /**
     * 返回物理分片数量。
     *
     * @return 分片数量
     */
    public int getShardCount() {
        return shardCount;
    }

    /**
     * 设置物理分片数量。
     *
     * @param shardCount 分片数量
     */
    public void setShardCount(int shardCount) {
        this.shardCount = shardCount;
    }

    /**
     * 返回 Snowflake 工作节点标识。
     *
     * @return 工作节点标识，未配置时为 {@code null}
     */
    public Integer getWorkerId() {
        return workerId;
    }

    /**
     * 设置 Snowflake 工作节点标识。
     *
     * @param workerId 工作节点标识
     */
    public void setWorkerId(Integer workerId) {
        this.workerId = workerId;
    }

    /**
     * 返回审计连接池最大连接数。
     *
     * @return 最大连接数
     */
    public int getMaximumPoolSize() {
        return maximumPoolSize;
    }

    /**
     * 设置审计连接池最大连接数。
     *
     * @param maximumPoolSize 最大连接数
     */
    public void setMaximumPoolSize(int maximumPoolSize) {
        this.maximumPoolSize = maximumPoolSize;
    }

    /**
     * 返回审计连接池最小空闲连接数。
     *
     * @return 最小空闲连接数
     */
    public int getMinimumIdle() {
        return minimumIdle;
    }

    /**
     * 设置审计连接池最小空闲连接数。
     *
     * @param minimumIdle 最小空闲连接数
     */
    public void setMinimumIdle(int minimumIdle) {
        this.minimumIdle = minimumIdle;
    }

    /**
     * 返回过渡 legacy 节点表名。
     *
     * @return legacy 表名；未配置时为 {@code null}
     */
    public String getLegacyTable() {
        return legacyTable;
    }

    /**
     * 设置过渡 legacy 节点表名。
     *
     * @param legacyTable legacy 表名
     */
    public void setLegacyTable(String legacyTable) {
        this.legacyTable = legacyTable;
    }

    /**
     * 返回旧记录 id 阈值。
     *
     * @return 小于该值的 id 路由 legacy
     */
    public long getLegacyMaxId() {
        return legacyMaxId;
    }

    /**
     * 设置旧记录 id 阈值。
     *
     * @param legacyMaxId 旧记录 id 阈值
     */
    public void setLegacyMaxId(long legacyMaxId) {
        this.legacyMaxId = legacyMaxId;
    }
}
