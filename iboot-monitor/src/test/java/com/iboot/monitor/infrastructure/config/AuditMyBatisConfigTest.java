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

package com.iboot.monitor.infrastructure.config;

import com.iboot.kernel.logging.AuditDataSourceProvider;
import com.iboot.kernel.logging.AuditUnavailableDataSource;
import com.iboot.monitor.infrastructure.audit.mapper.OperateLogMapper;
import com.iboot.monitor.infrastructure.interceptor.DataScopeInterceptor;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import javax.sql.DataSource;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link AuditMyBatisConfig} 的数据源选择与 Mapper 绑定测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AuditMyBatisConfigTest {

    /**
     * 未启用审计数据源时回退主数据源。
     */
    @Test
    void fallsBackToPrimaryWhenProviderIsAbsent() {
        DataSource primary = mock(DataSource.class);

        assertThat(AuditMyBatisConfig.selectDataSource(primary, null)).isSameAs(primary);
    }

    /**
     * 启用且可用时使用审计数据源。
     */
    @Test
    void usesAuditDataSourceWhenAvailable() {
        DataSource primary = mock(DataSource.class);
        DataSource audit = mock(DataSource.class);
        AuditDataSourceProvider provider = mock(AuditDataSourceProvider.class);
        when(provider.isAvailable()).thenReturn(true);
        when(provider.getDataSource()).thenReturn(audit);

        assertThat(AuditMyBatisConfig.selectDataSource(primary, provider)).isSameAs(audit);
    }

    /**
     * 启用但不可用时不回退主数据源，连接时返回明确错误。
     */
    @Test
    void failsClosedWhenProviderIsUnavailable() {
        DataSource primary = mock(DataSource.class);
        AuditDataSourceProvider provider = mock(AuditDataSourceProvider.class);
        when(provider.isAvailable()).thenReturn(false);

        DataSource selected = AuditMyBatisConfig.selectDataSource(primary, provider);

        assertThat(selected).isInstanceOf(AuditUnavailableDataSource.class);
        assertThatThrownBy(selected::getConnection)
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("审计数据源不可用");
    }

    /**
     * 审计工厂必须绑定审计 Mapper XML 并挂载数据权限拦截器。
     *
     * @throws Exception 工厂初始化失败时抛出
     */
    @Test
    @SuppressWarnings("unchecked")
    void bindsAuditMapperAndDataScopeInterceptor() throws Exception {
        DataSource primary = mock(DataSource.class);
        AuditDataSourceProvider provider = mock(AuditDataSourceProvider.class);
        when(provider.isAvailable()).thenReturn(false);
        ObjectProvider<AuditDataSourceProvider> providerLookup = mock(ObjectProvider.class);
        when(providerLookup.getIfAvailable()).thenReturn(provider);
        DataScopeInterceptor interceptor = mock(DataScopeInterceptor.class);

        SqlSessionFactory factory = new AuditMyBatisConfig()
                .auditSqlSessionFactory(primary, providerLookup, interceptor);

        assertThat(factory.getConfiguration().getInterceptors()).containsExactly(interceptor);
        assertThat(factory.getConfiguration().hasMapper(OperateLogMapper.class)).isTrue();
        assertThat(factory.getConfiguration().hasStatement(
                "com.iboot.monitor.infrastructure.audit.mapper.OperateLogMapper.selectById")).isTrue();
    }
}
