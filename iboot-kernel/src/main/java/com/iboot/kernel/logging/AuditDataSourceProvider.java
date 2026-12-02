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

import org.apache.shardingsphere.driver.api.yaml.YamlShardingSphereDataSourceFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;

/**
 * 审计分片数据源提供者。
 *
 * <p>把 ShardingSphere-JDBC 数据源与 {@link JdbcTemplate} 包在一个普通 Bean 里，而不是注册
 * {@link DataSource} 或 {@link JdbcTemplate} Bean：宿主服务的主数据源与主模板仍由原有自动配置
 * 或显式配置提供，审计数据源不会改变它们的注入结果。
 *
 * <p>创建失败时只记录错误并标记为不可用，由调用方决定跳过写入；审计不可用不应阻止业务服务
 * 启动。应用停止时关闭 ShardingSphere 数据源及其内部连接池。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class AuditDataSourceProvider implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AuditDataSourceProvider.class);

    /**
     * 主数据源 URL 的 Druid 配置键。
     */
    private static final String DRUID_URL = "spring.datasource.druid.url";

    /**
     * 主数据源 URL 的通用配置键。
     */
    private static final String PRIMARY_URL = "spring.datasource.url";

    /**
     * 主数据源账号的 Druid 配置键。
     */
    private static final String DRUID_USERNAME = "spring.datasource.druid.username";

    /**
     * 主数据源账号的通用配置键。
     */
    private static final String PRIMARY_USERNAME = "spring.datasource.username";

    /**
     * 主数据源口令的 Druid 配置键。
     */
    private static final String DRUID_PASSWORD = "spring.datasource.druid.password";

    /**
     * 主数据源口令的通用配置键。
     */
    private static final String PRIMARY_PASSWORD = "spring.datasource.password";

    private final String table;

    private final DataSource dataSource;

    private final JdbcTemplate jdbcTemplate;

    private AuditDataSourceProvider(String table, DataSource dataSource) {
        this.table = table;
        this.dataSource = dataSource;
        this.jdbcTemplate = dataSource == null ? null : new JdbcTemplate(dataSource);
    }

    /**
     * 按配置创建审计分片数据源。
     *
     * <p>连接参数优先使用 {@code iboot.audit.*}，缺失时依次回退
     * {@code spring.datasource.druid.*} 与 {@code spring.datasource.*}。创建失败不会抛出，
     * 而是返回一个不可用的提供者，并记录错误日志。
     *
     * @param properties      审计分片配置
     * @param environment     配置环境，用于回退主数据源参数
     * @param applicationName 应用名，仅用于错误日志
     * @return 审计数据源提供者；创建失败时 {@link #isAvailable()} 返回 {@code false}
     */
    public static AuditDataSourceProvider create(AuditDataSourceProperties properties,
                                                 Environment environment,
                                                 String applicationName) {
        String url = resolve(properties.getUrl(), environment, DRUID_URL, PRIMARY_URL);
        String username = resolve(properties.getUsername(), environment, DRUID_USERNAME, PRIMARY_USERNAME);
        String password = resolve(properties.getPassword(), environment, DRUID_PASSWORD, PRIMARY_PASSWORD);
        try {
            String yaml = AuditShardingYamlBuilder.build(properties, url, username, password);
            DataSource dataSource = YamlShardingSphereDataSourceFactory.createDataSource(
                    yaml.getBytes(StandardCharsets.UTF_8));
            log.info("审计分片数据源已启用：应用 {}，逻辑表 {}，分片数 {}，工作节点 {}",
                    applicationName, properties.getTable(), properties.getShardCount(),
                    properties.getWorkerId());
            return new AuditDataSourceProvider(properties.getTable(), dataSource);
        } catch (Exception e) {
            log.error("创建审计分片数据源失败，应用 {} 的审计写入将被跳过：{}",
                    applicationName, e.getMessage());
            return new AuditDataSourceProvider(properties.getTable(), null);
        }
    }

    /**
     * 解析连接参数：显式配置优先，其次 Druid 前缀，最后通用前缀。
     *
     * @param explicit    显式配置值
     * @param environment 配置环境
     * @param druidKey    Druid 前缀配置键
     * @param primaryKey  通用配置键
     * @return 解析后的值，可能为 {@code null}
     */
    static String resolve(String explicit, Environment environment, String druidKey, String primaryKey) {
        if (StringUtils.hasText(explicit)) {
            return explicit;
        }
        String value = environment.getProperty(druidKey);
        if (StringUtils.hasText(value)) {
            return value;
        }
        return environment.getProperty(primaryKey);
    }

    /**
     * 返回审计数据源是否可用。
     *
     * @return 创建成功时为 {@code true}
     */
    public boolean isAvailable() {
        return dataSource != null;
    }

    /**
     * 返回审计数据源。
     *
     * @return ShardingSphere 数据源；不可用时为 {@code null}
     */
    public DataSource getDataSource() {
        return dataSource;
    }

    /**
     * 返回绑定审计数据源的 JDBC 模板。
     *
     * @return JDBC 模板；不可用时为 {@code null}
     */
    public JdbcTemplate getJdbcTemplate() {
        return jdbcTemplate;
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
     * 关闭底层 ShardingSphere 数据源与连接池。
     */
    @Override
    public void close() {
        if (dataSource instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception e) {
                log.warn("关闭审计分片数据源失败：{}", e.getMessage());
            }
        }
    }
}
