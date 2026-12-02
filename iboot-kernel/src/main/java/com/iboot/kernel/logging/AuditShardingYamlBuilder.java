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

import org.springframework.util.StringUtils;

/**
 * 审计分片数据源的 ShardingSphere YAML 构造器。
 *
 * <p>把 {@link AuditDataSourceProperties} 与解析后的连接参数拼成 ShardingSphere-JDBC 需要的
 * YAML。使用单引号标量并按 YAML 规则转义单引号，避免 URL 中的 {@code &}、口令中的特殊字符
 * 改变文档结构。分片算法使用 {@code CLASS_BASED} 指向 {@link AuditIdShardingAlgorithm}：
 * 不能用 {@code id % N}，Snowflake 的低位序列会让连续插入集中到同一个分片。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
final class AuditShardingYamlBuilder {

    /**
     * MySQL 驱动类名；与各服务主数据源保持一致。
     */
    private static final String MYSQL_DRIVER = "com.mysql.cj.jdbc.Driver";

    /**
     * Hikari 数据源类名；审计连接池不使用 Druid，避免与主数据源插件耦合。
     */
    private static final String HIKARI_DATA_SOURCE = "com.zaxxer.hikari.HikariDataSource";

    private AuditShardingYamlBuilder() {
    }

    /**
     * 构造 ShardingSphere-JDBC YAML 文档。
     *
     * @param properties 审计分片配置
     * @param url        解析后的 JDBC URL
     * @param username   解析后的账号
     * @param password   解析后的口令
     * @return UTF-8 YAML 文档
     * @throws IllegalStateException 配置不合法或连接参数为空时抛出
     */
    static String build(AuditDataSourceProperties properties, String url, String username, String password) {
        properties.validate();
        String jdbcUrl = requireSingleLine(url, "iboot.audit.url");
        String user = requireSingleLine(username, "iboot.audit.username");
        String secret = password == null ? "" : password;
        requireNoLineBreak(secret, "iboot.audit.password");

        String table = properties.getTable();
        String algorithm = "audit_id";
        int lastShard = properties.getShardCount() - 1;
        String actualDataNodes = "ds_0." + table + "_${0.." + lastShard + "}";
        if (StringUtils.hasText(properties.getLegacyTable())) {
            actualDataNodes += ",ds_0." + properties.getLegacyTable();
        }

        StringBuilder yaml = new StringBuilder(1024);
        yaml.append("databaseName: ").append(quote(properties.getDatabaseName())).append('\n');
        yaml.append("dataSources:\n");
        yaml.append("  ds_0:\n");
        yaml.append("    dataSourceClassName: ").append(quote(HIKARI_DATA_SOURCE)).append('\n');
        yaml.append("    driverClassName: ").append(quote(MYSQL_DRIVER)).append('\n');
        yaml.append("    jdbcUrl: ").append(quote(jdbcUrl)).append('\n');
        yaml.append("    username: ").append(quote(user)).append('\n');
        yaml.append("    password: ").append(quote(secret)).append('\n');
        yaml.append("    maximumPoolSize: ").append(properties.getMaximumPoolSize()).append('\n');
        yaml.append("    minimumIdle: ").append(properties.getMinimumIdle()).append('\n');
        yaml.append("rules:\n");
        yaml.append("  - !SHARDING\n");
        yaml.append("    tables:\n");
        yaml.append("      ").append(table).append(":\n");
        yaml.append("        actualDataNodes: '").append(actualDataNodes).append("'\n");
        yaml.append("        tableStrategy:\n");
        yaml.append("          standard:\n");
        yaml.append("            shardingColumn: id\n");
        yaml.append("            shardingAlgorithmName: ").append(algorithm).append('\n');
        yaml.append("        keyGenerateStrategy:\n");
        yaml.append("          column: id\n");
        yaml.append("          keyGeneratorName: snowflake\n");
        yaml.append("    shardingAlgorithms:\n");
        yaml.append("      ").append(algorithm).append(":\n");
        yaml.append("        type: CLASS_BASED\n");
        yaml.append("        props:\n");
        yaml.append("          strategy: STANDARD\n");
        yaml.append("          algorithmClassName: com.iboot.kernel.logging.AuditIdShardingAlgorithm\n");
        yaml.append("          shard-count: ").append(properties.getShardCount()).append('\n');
        if (StringUtils.hasText(properties.getLegacyTable())) {
            yaml.append("          legacy-table: ").append(properties.getLegacyTable()).append('\n');
            yaml.append("          legacy-max-id: ").append(properties.getLegacyMaxId()).append('\n');
        }
        yaml.append("    keyGenerators:\n");
        yaml.append("      snowflake:\n");
        yaml.append("        type: SNOWFLAKE\n");
        yaml.append("        props:\n");
        yaml.append("          worker-id: ").append(properties.getWorkerId()).append('\n');
        return yaml.toString();
    }

    /**
     * 校验连接参数非空且只有一行。
     *
     * @param value    参数值
     * @param property 配置项名称，用于错误消息
     * @return 原值
     * @throws IllegalStateException 参数为空时抛出
     */
    private static String requireSingleLine(String value, String property) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException(property + " 在启用审计分片数据源时必须配置");
        }
        requireNoLineBreak(value, property);
        return value;
    }

    /**
     * 拒绝换行，避免单行标量被 YAML 折叠后改变语义。
     *
     * @param value    参数值
     * @param property 配置项名称
     * @throws IllegalStateException 包含换行符时抛出
     */
    private static void requireNoLineBreak(String value, String property) {
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalStateException(property + " 不能包含换行符");
        }
    }

    /**
     * 按 YAML 单引号标量规则转义。
     *
     * @param value 原始值
     * @return 单引号包裹的标量
     */
    private static String quote(String value) {
        return "'" + value.replace("'", "''") + "'";
    }
}
