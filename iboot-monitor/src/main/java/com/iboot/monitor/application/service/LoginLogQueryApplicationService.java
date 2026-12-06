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
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 登录日志列表查询应用服务。
 *
 * <p>把公开日志页与 Agent 内部工具端点共用的「带条件/不带条件」分页分支与响应映射收口，
 * 保证两个入口使用同一套筛选条件与总数统计。本类只读。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
public class LoginLogQueryApplicationService {

    /**
     * 默认页码。
     */
    private static final int DEFAULT_PAGE_NUM = 1;

    /**
     * 默认每页数量。
     */
    private static final int DEFAULT_PAGE_SIZE = 10;

    private final LoginLogApplicationService loginLogApplicationService;

    /**
     * 创建查询服务。
     *
     * @param loginLogApplicationService 登录日志应用服务
     */
    public LoginLogQueryApplicationService(final LoginLogApplicationService loginLogApplicationService) {
        this.loginLogApplicationService = loginLogApplicationService;
    }

    /**
     * 分页查询登录日志。
     *
     * @param pageNum   页码，从 1 开始；为 {@code null} 时使用默认值
     * @param pageSize  每页数量；为 {@code null} 时使用默认值
     * @param username  用户名关键字，可为 {@code null}
     * @param ipAddress IP 关键字，可为 {@code null}
     * @param status    状态：0-失败，1-成功；可为 {@code null}
     * @param beginTime 开始时间，可为 {@code null}
     * @param endTime   结束时间，可为 {@code null}
     * @return 登录日志分页结果
     */
    public PageResult<LoginLogResponse> page(final Integer pageNum, final Integer pageSize, final String username,
                                             final String ipAddress, final Integer status,
                                             final LocalDateTime beginTime, final LocalDateTime endTime) {
        int num = pageNum == null ? DEFAULT_PAGE_NUM : pageNum;
        int size = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        List<LoginLog> logs;
        long total;
        if (username != null || ipAddress != null || status != null || beginTime != null || endTime != null) {
            logs = loginLogApplicationService.getLoginLogPageByCondition(username, ipAddress, status, beginTime,
                    endTime, num, size);
            total = loginLogApplicationService.countLoginLogsByCondition(username, ipAddress, status, beginTime,
                    endTime);
        } else {
            logs = loginLogApplicationService.getLoginLogPage(num, size);
            total = loginLogApplicationService.countLoginLogs();
        }
        List<LoginLogResponse> responses = logs.stream().map(LoginLogResponse::from).toList();
        return new PageResult<>(responses, total, num, size);
    }
}
