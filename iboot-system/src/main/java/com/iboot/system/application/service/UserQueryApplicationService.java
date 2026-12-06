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
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 用户列表查询应用服务。
 *
 * <p>把「带条件/不带条件」的分页分支与响应映射从公开控制器和内部工具端点中收口，
 * 保证两个入口使用同一套筛选条件与总数统计。本类只读，不执行事务性写操作。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
public class UserQueryApplicationService {

    /**
     * 默认页码。
     */
    private static final int DEFAULT_PAGE_NUM = 1;

    /**
     * 默认每页数量。
     */
    private static final int DEFAULT_PAGE_SIZE = 10;

    private final UserApplicationService userApplicationService;

    private final UserMapper userMapper;

    /**
     * 创建查询服务。
     *
     * @param userApplicationService 用户应用服务
     * @param userMapper             用户响应映射器
     */
    public UserQueryApplicationService(final UserApplicationService userApplicationService,
                                       final UserMapper userMapper) {
        this.userApplicationService = userApplicationService;
        this.userMapper = userMapper;
    }

    /**
     * 分页查询用户列表。
     *
     * <p>任一带条件参数非空时走条件查询，否则查询全部未删除用户；
     * 查询条件与总数统计使用同一组筛选条件。
     *
     * @param pageNum  页码，从 1 开始；为 {@code null} 时使用默认值
     * @param pageSize 每页数量；为 {@code null} 时使用默认值
     * @param username 用户名关键字，可为 {@code null}
     * @param phone    手机号关键字，可为 {@code null}
     * @param status   状态：0-停用，1-启用；可为 {@code null}
     * @return 分页结果
     */
    public PageResult<UserResponse> page(final Integer pageNum, final Integer pageSize, final String username,
                                         final String phone, final Integer status) {
        int num = pageNum == null ? DEFAULT_PAGE_NUM : pageNum;
        int size = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        List<User> users;
        long total;
        if (username != null || phone != null || status != null) {
            users = userApplicationService.getUserPageByCondition(username, phone, status, num, size);
            total = userApplicationService.countUsersByCondition(username, phone, status);
        } else {
            users = userApplicationService.getUserPage(num, size);
            total = userApplicationService.countUsers();
        }
        return new PageResult<>(userMapper.toResponseList(users), total, num, size);
    }
}
