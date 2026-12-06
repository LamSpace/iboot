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

package com.iboot.system.application.service;

import com.iboot.kernel.web.PageResult;
import com.iboot.system.application.mapper.system.UserMapper;
import com.iboot.system.domain.system.model.User;
import com.iboot.system.interfaces.dto.response.UserResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link UserQueryApplicationService} 的分页分支测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class UserQueryApplicationServiceTest {

    private final UserApplicationService userApplicationService = mock(UserApplicationService.class);

    private final UserMapper userMapper = mock(UserMapper.class);

    private final UserQueryApplicationService service =
            new UserQueryApplicationService(userApplicationService, userMapper);

    /**
     * 无筛选条件时查询全部用户。
     */
    @Test
    void pageWithoutFiltersUsesUnfilteredQuery() {
        when(userApplicationService.getUserPage(1, 10)).thenReturn(List.of(new User()));
        when(userApplicationService.countUsers()).thenReturn(1L);
        when(userMapper.toResponseList(anyList())).thenReturn(List.of(UserResponse.builder().id(10L).build()));

        PageResult<UserResponse> result = service.page(null, null, null, null, null);

        assertThat(result.getTotal()).isEqualTo(1L);
        assertThat(result.getData()).hasSize(1);
        verify(userApplicationService, never()).getUserPageByCondition(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt());
    }

    /**
     * 任一筛选条件非空时使用条件查询。
     */
    @Test
    void pageWithFiltersUsesConditionalQuery() {
        when(userApplicationService.getUserPageByCondition("ali", null, 1, 2, 5))
                .thenReturn(List.of(new User()));
        when(userApplicationService.countUsersByCondition("ali", null, 1)).thenReturn(3L);
        when(userMapper.toResponseList(anyList())).thenReturn(List.of(UserResponse.builder().id(10L).build()));

        PageResult<UserResponse> result = service.page(2, 5, "ali", null, 1);

        assertThat(result.getTotal()).isEqualTo(3L);
        assertThat(result.getPageNum()).isEqualTo(2);
        assertThat(result.getPageSize()).isEqualTo(5);
        verify(userApplicationService).getUserPageByCondition("ali", null, 1, 2, 5);
        verify(userApplicationService).countUsersByCondition("ali", null, 1);
    }
}
