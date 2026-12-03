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

package com.iboot.monitor.infrastructure.persistence.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 登录日志清理语句的 SQL 形态测试。
 *
 * <p>直接解析真实的 {@code mapper/LoginLogMapper.xml}，验证 {@code beforeDate} 为空时
 * 生成无边界的 {@code DELETE}，非空时生成按 {@code login_time} 过滤的 {@code DELETE}。
 * 不连接数据库，避免为单条条件语句引入 Testcontainers。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class LoginLogMapperXmlTest {

    /**
     * Mapper XML 的 classpath 位置。
     */
    private static final String RESOURCE = "mapper/LoginLogMapper.xml";

    /**
     * 待验证的语句 ID。
     */
    private static final String STATEMENT = LoginLogMapper.class.getName() + ".deleteBeforeDate";

    /**
     * 解析一次 XML 后复用的 MyBatis 配置。
     */
    private static Configuration configuration;

    /**
     * 解析登录日志 Mapper XML。
     *
     * @throws Exception 资源读取或解析失败时抛出
     */
    @BeforeAll
    static void parseMapper() throws Exception {
        configuration = new Configuration();
        try (InputStream input = Resources.getResourceAsStream(RESOURCE)) {
            new XMLMapperBuilder(input, configuration, RESOURCE, configuration.getSqlFragments()).parse();
        }
    }

    /**
     * 未传日期时（前端“清空”按钮）必须删除全部记录。
     */
    @Test
    void deletesAllRowsWhenBeforeDateIsNull() {
        Map<String, Object> params = new HashMap<>();
        params.put("beforeDate", null);

        BoundSql boundSql = boundSql(params);

        assertThat(boundSql.getSql()).doesNotContain("WHERE");
        assertThat(boundSql.getParameterMappings()).isEmpty();
    }

    /**
     * 传入日期时保留原有按时间清理的语义。
     */
    @Test
    void deletesRowsBeforeDateWhenProvided() {
        Map<String, Object> params = new HashMap<>();
        params.put("beforeDate", LocalDateTime.of(2026, 1, 1, 0, 0));

        BoundSql boundSql = boundSql(params);

        assertThat(boundSql.getSql()).contains("WHERE login_time < ?");
        assertThat(boundSql.getParameterMappings()).hasSize(1);
    }

    /**
     * 按参数生成删除语句。
     *
     * @param params 参数映射
     * @return 绑定后的 SQL
     */
    private static BoundSql boundSql(Map<String, Object> params) {
        MappedStatement statement = configuration.getMappedStatement(STATEMENT);
        return statement.getBoundSql(params);
    }
}
