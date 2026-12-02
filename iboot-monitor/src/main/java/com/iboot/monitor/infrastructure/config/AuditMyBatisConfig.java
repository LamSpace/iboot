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
import com.iboot.monitor.infrastructure.interceptor.DataScopeInterceptor;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import javax.sql.DataSource;

/**
 * 审计日志读路径的 MyBatis 配置。
 *
 * <p>操作日志的 Mapper 独立于主扫描包，绑定到审计数据源：启用审计分片时读取逻辑表
 * {@code sys_operate_log} 的全部分片；未启用时回退主数据源，保持迁移前行为。启用但
 * 数据源不可用时使用失败关闭数据源，避免回退到已不存在逻辑表的主数据源。
 *
 * <p>两个 SqlSessionFactory 并存，因此主配置显式引用 {@code sqlSessionFactory}，这里用
 * {@code auditSqlSessionTemplate} 绑定审计 Mapper；审计工厂同样挂载
 * {@link DataScopeInterceptor}，数据范围语义与主读路径一致。
 *
 * @author iBoot Team
 * @since 1.0.0
 * @see MyBatisConfig
 */
@Configuration
@MapperScan(basePackages = "com.iboot.monitor.infrastructure.audit.mapper",
        sqlSessionTemplateRef = "auditSqlSessionTemplate")
public class AuditMyBatisConfig {

    /**
     * 选择审计读路径的数据源。
     *
     * @param primary  主数据源
     * @param provider 审计数据源提供者；未启用时为 {@code null}
     * @return 审计数据源；启用但不可用时返回失败关闭数据源
     */
    static DataSource selectDataSource(DataSource primary, AuditDataSourceProvider provider) {
        if (provider == null) {
            return primary;
        }
        if (provider.isAvailable()) {
            return provider.getDataSource();
        }
        return new AuditUnavailableDataSource("审计数据源不可用，操作日志读取已拒绝");
    }

    /**
     * 创建审计日志的 SqlSessionFactory。
     *
     * @param dataSource            主数据源
     * @param auditDataSourceProvider 审计数据源提供者，可缺省
     * @param dataScopeInterceptor  数据权限拦截器
     * @return 绑定审计数据源与审计 Mapper XML 的工厂
     * @throws Exception 初始化失败时抛出
     */
    @Bean("auditSqlSessionFactory")
    public SqlSessionFactory auditSqlSessionFactory(
            DataSource dataSource,
            ObjectProvider<AuditDataSourceProvider> auditDataSourceProvider,
            DataScopeInterceptor dataScopeInterceptor) throws Exception {
        SqlSessionFactoryBean sessionFactory = new SqlSessionFactoryBean();
        sessionFactory.setDataSource(
                selectDataSource(dataSource, auditDataSourceProvider.getIfAvailable()));

        org.apache.ibatis.session.Configuration configuration = new org.apache.ibatis.session.Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setCacheEnabled(false);
        sessionFactory.setConfiguration(configuration);

        sessionFactory.setPlugins(new Interceptor[]{dataScopeInterceptor});
        sessionFactory.setMapperLocations(
                new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/audit/*.xml"));
        return sessionFactory.getObject();
    }

    /**
     * 创建审计 Mapper 使用的 SqlSessionTemplate。
     *
     * @param auditSqlSessionFactory 审计 SqlSessionFactory
     * @return 绑定审计工厂的模板
     */
    @Bean("auditSqlSessionTemplate")
    public SqlSessionTemplate auditSqlSessionTemplate(
            @Qualifier("auditSqlSessionFactory") SqlSessionFactory auditSqlSessionFactory) {
        return new SqlSessionTemplate(auditSqlSessionFactory);
    }
}
