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

package com.iboot.job.infrastructure.interceptor;

import com.iboot.job.common.annotation.DataScope;
import com.iboot.job.infrastructure.security.PermissionScopeClient;
import com.iboot.kernel.security.Constants;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Invocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 数据权限拦截器的服务主体测试。
 *
 * <p>服务主体只访问内部只读端点，读取日志时不应再查询用户数据范围；用户路径由既有测试覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class DataScopeInterceptorTest {

    private final PermissionScopeClient permissionScopeClient = mock(PermissionScopeClient.class);

    private final DataScopeInterceptor interceptor = new DataScopeInterceptor(
            permissionScopeClient, mock(DataScopeSqlBuilder.class));

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void servicePrincipalSkipsUserScopeLookup() throws Throwable {
        setServicePrincipal();
        MappedStatement statement = mock(MappedStatement.class);
        when(statement.getId()).thenReturn(TestMapper.class.getName() + ".find");
        Invocation invocation = mock(Invocation.class);
        when(invocation.getArgs()).thenReturn(new Object[]{statement, new Object()});
        when(invocation.proceed()).thenReturn("ok");

        Object result = interceptor.intercept(invocation);

        assertThat(result).isEqualTo("ok");
        verify(permissionScopeClient, never()).fetchCurrentUserScope();
        verify(invocation).proceed();
    }

    private void setServicePrincipal() {
        Map<String, Object> principal = Map.of(
                Constants.USER_ID, 0L,
                Constants.PRINCIPAL_TYPE, Constants.PRINCIPAL_TYPE_SERVICE,
                Constants.CLIENT_ID, "iboot-job");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    /**
     * 供拦截器按 MappedStatement id 反查注解的测试 Mapper。
     */
    interface TestMapper {

        /**
         * 带数据权限标记的查询。
         *
         * @return 查询结果
         */
        @DataScope
        Object find();
    }
}
