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

package com.iboot.monitor.interfaces.controller;

import com.iboot.kernel.web.PageResult;
import com.iboot.kernel.web.Result;
import com.iboot.monitor.application.service.LoginLogQueryApplicationService;
import com.iboot.monitor.interfaces.dto.response.LoginLogResponse;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 智能体登录日志工具内部接口。
 *
 * <p>仅供 {@code iboot-ai} 调用，路径不在 {@code /api/**} 下，不进入网关外部路由。
 * 端点保留 JWT 认证与 {@code loginlog:list} 权限校验；调用方证书身份由服务间授权
 * 限制为 {@code iboot-ai}。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Hidden
@RestController
@RequestMapping("/internal/agent-tools/monitor")
public class InternalAgentToolLogController {

    private final LoginLogQueryApplicationService loginLogQueryApplicationService;

    /**
     * 创建内部工具控制器。
     *
     * @param loginLogQueryApplicationService 登录日志查询服务
     */
    public InternalAgentToolLogController(final LoginLogQueryApplicationService loginLogQueryApplicationService) {
        this.loginLogQueryApplicationService = loginLogQueryApplicationService;
    }

    /**
     * 分页查询登录日志。
     *
     * @param pageNum   页码，从 1 开始
     * @param pageSize  每页数量
     * @param username  用户名关键字，可为 {@code null}
     * @param ipAddress IP 关键字，可为 {@code null}
     * @param status    状态：0-失败，1-成功；可为 {@code null}
     * @param beginTime 开始时间，可为 {@code null}
     * @param endTime   结束时间，可为 {@code null}
     * @return 登录日志分页结果
     */
    @GetMapping("/login-logs")
    @PreAuthorize("hasAuthority('loginlog:list')")
    public Result<PageResult<LoginLogResponse>> loginLogs(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String ipAddress,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime beginTime,
            @RequestParam(required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime) {
        return Result.success(loginLogQueryApplicationService.page(pageNum, pageSize, username, ipAddress, status,
                beginTime, endTime));
    }
}
