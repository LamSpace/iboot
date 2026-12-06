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

package com.iboot.system.interfaces.controller;

import com.iboot.kernel.web.PageResult;
import com.iboot.kernel.web.Result;
import com.iboot.system.application.service.UserQueryApplicationService;
import com.iboot.system.interfaces.dto.response.UserResponse;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 智能体用户工具内部接口。
 *
 * <p>仅供 {@code iboot-ai} 调用，路径不在 {@code /api/**} 下，不进入网关外部路由，
 * 也不套 CloudEvents 响应信封。端点保留 JWT 认证与 {@code user:list} 权限校验，
 * 身份与数据范围由本服务决定；调用方证书身份由服务间授权限制为 {@code iboot-ai}。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Hidden
@RestController
@RequestMapping("/internal/agent-tools/system")
public class InternalAgentToolUserController {

    private final UserQueryApplicationService userQueryApplicationService;

    /**
     * 创建内部工具控制器。
     *
     * @param userQueryApplicationService 用户列表查询服务
     */
    public InternalAgentToolUserController(final UserQueryApplicationService userQueryApplicationService) {
        this.userQueryApplicationService = userQueryApplicationService;
    }

    /**
     * 分页查询用户列表。
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页数量
     * @param username 用户名关键字，可为 {@code null}
     * @param phone    手机号关键字，可为 {@code null}
     * @param status   状态：0-停用，1-启用；可为 {@code null}
     * @return 用户分页结果
     */
    @GetMapping("/users")
    @PreAuthorize("hasAuthority('user:list')")
    public Result<PageResult<UserResponse>> users(@RequestParam(defaultValue = "1") Integer pageNum,
                                                  @RequestParam(defaultValue = "10") Integer pageSize,
                                                  @RequestParam(required = false) String username,
                                                  @RequestParam(required = false) String phone,
                                                  @RequestParam(required = false) Integer status) {
        return Result.success(userQueryApplicationService.page(pageNum, pageSize, username, phone, status));
    }
}
