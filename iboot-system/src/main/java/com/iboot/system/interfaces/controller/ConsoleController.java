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

import com.iboot.kernel.web.Result;
import com.iboot.system.application.service.console.ConsoleCredentialApplicationService;
import com.iboot.system.application.service.console.ConsoleDefinition;
import com.iboot.system.interfaces.dto.response.ConsoleCredentialResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * 门户控制台入口控制器。
 *
 * <p>向门户提供控制台登录凭据的展示数据。接口按控制台权限校验调用者，并按
 * {@code full}/{@code hint}/{@code none} 模式裁剪响应；响应禁止缓存。
 *
 * @author iBoot Team
 * @since 1.0.0
 * @see ConsoleCredentialApplicationService
 */
@Tag(name = "控制台入口")
@RestController
@RequestMapping("/api/system/consoles")
public class ConsoleController {

    private final ConsoleCredentialApplicationService credentialApplicationService;

    /**
     * 创建控制器。
     *
     * @param credentialApplicationService 凭据应用服务
     */
    public ConsoleController(ConsoleCredentialApplicationService credentialApplicationService) {
        this.credentialApplicationService = credentialApplicationService;
    }

    /**
     * 查询控制台登录凭据。
     *
     * @param consoleId 控制台 id
     * @param response  HTTP 响应，用于设置 404 状态与禁止缓存头
     * @return 凭据展示数据；控制台不存在时返回 404
     */
    @Operation(summary = "查询控制台登录凭据", description = "按控制台权限返回 full/hint/none 三种展示数据")
    @GetMapping(version = "1", value = "/{consoleId}/credentials")
    public Result<ConsoleCredentialResponse> getCredentials(@PathVariable String consoleId,
                                                            HttpServletResponse response) {
        Optional<ConsoleDefinition> definition = credentialApplicationService.find(consoleId);
        if (definition.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return Result.error(404, "控制台不存在");
        }
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return Result.success(credentialApplicationService.getCredentials(definition.get()));
    }

}
