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

package com.iboot.monitor.application.service;

import com.iboot.kernel.web.PageResult;
import com.iboot.monitor.domain.monitor.model.LoginLog;
import com.iboot.monitor.interfaces.dto.response.LoginLogResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link LoginLogQueryApplicationService} 的分页分支测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class LoginLogQueryApplicationServiceTest {

    private final LoginLogApplicationService loginLogApplicationService = mock(LoginLogApplicationService.class);

    private final LoginLogQueryApplicationService service =
            new LoginLogQueryApplicationService(loginLogApplicationService);

    /**
     * 无筛选条件时查询全部登录日志。
     */
    @Test
    void pageWithoutFiltersUsesUnfilteredQuery() {
        when(loginLogApplicationService.getLoginLogPage(1, 10)).thenReturn(List.of(loginLog()));
        when(loginLogApplicationService.countLoginLogs()).thenReturn(1L);

        PageResult<LoginLogResponse> result = service.page(null, null, null, null, null, null, null);

        assertThat(result.getTotal()).isEqualTo(1L);
        assertThat(result.getData()).hasSize(1);
        verify(loginLogApplicationService, never()).getLoginLogPageByCondition(
                any(), any(), any(), any(), any(), anyInt(), anyInt());
    }

    /**
     * 任一筛选条件非空时使用条件查询。
     */
    @Test
    void pageWithFiltersUsesConditionalQuery() {
        when(loginLogApplicationService.getLoginLogPageByCondition("ali", null, 0, null, null, 2, 5))
                .thenReturn(List.of(loginLog()));
        when(loginLogApplicationService.countLoginLogsByCondition("ali", null, 0, null, null))
                .thenReturn(3L);

        PageResult<LoginLogResponse> result = service.page(2, 5, "ali", null, 0, null, null);

        assertThat(result.getTotal()).isEqualTo(3L);
        assertThat(result.getPageNum()).isEqualTo(2);
        assertThat(result.getPageSize()).isEqualTo(5);
        verify(loginLogApplicationService).getLoginLogPageByCondition("ali", null, 0, null, null, 2, 5);
        verify(loginLogApplicationService).countLoginLogsByCondition("ali", null, 0, null, null);
    }

    private LoginLog loginLog() {
        LoginLog log = new LoginLog();
        log.setId(1L);
        log.setUsername("admin");
        log.setMessage("登录成功");
        return log;
    }
}
