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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link KernelLoggingAutoConfiguration} 的启动测试。
 *
 * <p>验证默认表名可以直接启动、非法写入目标会让启动失败、审计分片数据源只以提供者形式存在，
 * 以及启用与关闭两条记录器路径。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class KernelLoggingAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(KernelLoggingAutoConfiguration.class));

    /**
     * 未配置写入目标时使用默认表名并正常启动。
     */
    @Test
    void startsWithDefaultTableName() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(OperateLogRecorder.class);
            assertThat(context).doesNotHaveBean(AuditDataSourceProvider.class);
        });
    }

    /**
     * 非法的写入目标必须让启动失败，而不是运行期静默写错表。
     */
    @Test
    void failsWhenTableNameIsInvalid() {
        runner.withPropertyValues("iboot.logging.operate-log-table=sys_operate_log;drop")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("operate-log-table");
                });
    }

    /**
     * 审计分片数据源只注册为提供者，不额外注册 DataSource 或 JdbcOperations Bean。
     */
    @Test
    void registersNoAdditionalDataSourceBeans() {
        runner.withUserConfiguration(UnavailableAuditProviderConfiguration.class)
                .withPropertyValues("iboot.audit.enabled=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AuditDataSourceProvider.class);
                    assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
                    assertThat(context.getBeanNamesForType(JdbcOperations.class)).isEmpty();
                });
    }

    /**
     * 启用审计分片数据源时，记录器写入提供者的逻辑表而不是主数据源。
     */
    @Test
    void usesAuditProviderWhenEnabled() {
        CapturingAuditProviderConfiguration.reset();

        runner.withUserConfiguration(CapturingAuditProviderConfiguration.class)
                .withPropertyValues("iboot.audit.enabled=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    OperateLogRecorder recorder = context.getBean(OperateLogRecorder.class);
                    recorder.record(sample());
                    assertThat(CapturingAuditProviderConfiguration.CAPTURED_SQL.get())
                            .contains("INSERT INTO audit_log");
                });
    }

    /**
     * 审计目标不可达时只记录错误，不阻止上下文启动。
     */
    @Test
    void startupVerificationDoesNotBlockContext() {
        Logger logger = (Logger) LoggerFactory.getLogger(OperateLogRecorder.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            runner.withUserConfiguration(FailingAuditProviderConfiguration.class)
                    .withPropertyValues("iboot.audit.enabled=true")
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context).hasSingleBean(OperateLogRecorder.class);
                        context.getBean(ApplicationRunner.class).run(null);
                    });
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list)
                .anySatisfy(event -> {
                    assertThat(event.getLevel()).isEqualTo(Level.ERROR);
                    assertThat(event.getFormattedMessage()).contains("不可达");
                });
    }

    /**
     * 启用审计分片数据源时，自动配置会创建提供者 Bean；参数不完整时降级为不可用，
     * 但不阻止上下文启动。
     */
    @Test
    void createsAuditProviderBeanWhenEnabled() {
        runner.withPropertyValues(
                        "iboot.audit.enabled=true",
                        "iboot.audit.url=jdbc:mysql://localhost:3306/iboot")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AuditDataSourceProvider.class);
                    assertThat(context).hasSingleBean(OperateLogRecorder.class);
                });
    }

    /**
     * 提供不可用审计数据源的测试配置；不访问网络。
     */
    @TestConfiguration
    static class UnavailableAuditProviderConfiguration {

        @Bean
        AuditDataSourceProvider auditDataSourceProvider() {
            AuditDataSourceProperties properties = new AuditDataSourceProperties();
            properties.setEnabled(true);
            properties.setWorkerId(1);
            properties.setShardCount(4);
            return AuditDataSourceProvider.create(properties, new MockEnvironment(), "test");
        }
    }

    /**
     * 提供可捕获 SQL 的审计数据源与同步执行器。
     */
    @TestConfiguration
    static class CapturingAuditProviderConfiguration {

        private static final AtomicReference<String> CAPTURED_SQL = new AtomicReference<>();

        @Bean
        AuditDataSourceProvider auditDataSourceProvider() {
            AuditDataSourceProvider provider = mock(AuditDataSourceProvider.class);
            JdbcTemplate template = new JdbcTemplate() {
                @Override
                public int update(String sql, Object... args) {
                    CAPTURED_SQL.set(sql);
                    return 1;
                }
            };
            when(provider.getJdbcTemplate()).thenReturn(template);
            when(provider.getTable()).thenReturn("audit_log");
            return provider;
        }

        @Bean(name = "operateLogTaskExecutor")
        Executor operateLogTaskExecutor() {
            return Runnable::run;
        }

        static void reset() {
            CAPTURED_SQL.set(null);
        }
    }

    /**
     * 提供启动校验必然失败的审计数据源。
     */
    @TestConfiguration
    static class FailingAuditProviderConfiguration {

        @Bean
        AuditDataSourceProvider auditDataSourceProvider() {
            AuditDataSourceProvider provider = mock(AuditDataSourceProvider.class);
            JdbcTemplate template = new JdbcTemplate() {
                @Override
                public List<Map<String, Object>> queryForList(String sql) {
                    throw new DataAccessResourceFailureException("down");
                }
            };
            when(provider.getJdbcTemplate()).thenReturn(template);
            when(provider.getTable()).thenReturn("audit_log");
            return provider;
        }
    }

    private OperateLog sample() {
        return OperateLog.builder()
                .title("登录")
                .businessType(0)
                .requestMethod("POST")
                .operatorName("tester")
                .status(1)
                .authType("SESSION")
                .build();
    }
}
