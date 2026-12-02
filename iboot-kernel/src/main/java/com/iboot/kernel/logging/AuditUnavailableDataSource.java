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

import org.springframework.jdbc.datasource.AbstractDataSource;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * 审计数据源不可用时的失败关闭数据源。
 *
 * <p>启用审计分片数据源但提供者创建失败时，读路径必须返回明确错误，而不是回退主数据源；
 * 迁移后主数据源上的逻辑表已不存在，回退会把错误隐藏成“表不存在”。该数据源在
 * {@link #getConnection()} 时立即抛出带业务含义的异常，业务请求不受影响。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class AuditUnavailableDataSource extends AbstractDataSource {

    private final String message;

    /**
     * 创建失败关闭数据源。
     *
     * @param message 连接时抛出的错误消息
     */
    public AuditUnavailableDataSource(String message) {
        this.message = message;
    }

    /**
     * 任何连接请求都失败。
     *
     * @return 不会返回
     * @throws SQLException 总是抛出
     */
    @Override
    public Connection getConnection() throws SQLException {
        throw new SQLException(message);
    }

    /**
     * 带账号的连接请求同样失败。
     *
     * @param username 账号
     * @param password 口令
     * @return 不会返回
     * @throws SQLException 总是抛出
     */
    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        throw new SQLException(message);
    }
}
