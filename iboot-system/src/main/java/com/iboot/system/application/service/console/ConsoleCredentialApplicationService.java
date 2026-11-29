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

package com.iboot.system.application.service.console;

import com.iboot.kernel.security.SecurityUtils;
import com.iboot.system.application.service.ConfigApplicationService;
import com.iboot.system.common.util.ConfigEnvResolver;
import com.iboot.system.interfaces.dto.response.ConsoleCredentialResponse;
import org.springframework.core.env.Environment;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 控制台登录凭据查询服务。
 *
 * <p>按控制台权限校验调用者，读取 {@code sys.console.*} 配置与同名环境变量覆盖值，
 * 并按 {@code full}/{@code hint}/{@code none} 模式裁剪响应。full 仅用于开发调试，
 * hint 用于生产，不返回明文密码。
 *
 * @author iBoot Team
 * @since 1.0.0
 * @see ConsoleDefinition
 */
@Service
public class ConsoleCredentialApplicationService {

    /**
     * 凭据展示模式配置键。
     */
    static final String MODE_KEY = "sys.console.credentials.mode";

    /**
     * 开发调试模式：返回明文密码。
     */
    static final String MODE_FULL = "full";

    /**
     * 生产模式：只返回账号与来源。
     */
    static final String MODE_HINT = "hint";

    private final ConfigApplicationService configApplicationService;

    private final Environment environment;

    /**
     * 创建服务。
     *
     * @param configApplicationService 配置应用服务
     * @param environment              部署环境，用于读取环境变量覆盖值
     */
    public ConsoleCredentialApplicationService(ConfigApplicationService configApplicationService,
                                               Environment environment) {
        this.configApplicationService = configApplicationService;
        this.environment = environment;
    }

    /**
     * 按 id 查找控制台定义。
     *
     * @param consoleId 控制台 id
     * @return 控制台定义；未找到时为空
     */
    public Optional<ConsoleDefinition> find(String consoleId) {
        return ConsoleDefinition.fromId(consoleId);
    }

    /**
     * 查询控制台登录凭据。
     *
     * @param definition 控制台定义
     * @return 按展示模式裁剪后的凭据
     * @throws AccessDeniedException 调用者缺少该控制台权限时抛出
     */
    public ConsoleCredentialResponse getCredentials(ConsoleDefinition definition) {
        assertPermission(definition);
        if (!definition.isLoginRequired()) {
            return ConsoleCredentialResponse.none(definition.getId());
        }
        String mode = resolveMode();
        String username = resolve(definition.usernameKey());
        String usernameSource = resolve(definition.usernameSourceKey());
        String passwordSource = resolve(definition.passwordSourceKey());
        if (MODE_FULL.equals(mode)) {
            String password = resolve(definition.passwordKey());
            return ConsoleCredentialResponse.full(definition.getId(), username, usernameSource,
                    password, passwordSource);
        }
        return ConsoleCredentialResponse.hint(definition.getId(), username, usernameSource, passwordSource);
    }

    private void assertPermission(ConsoleDefinition definition) {
        if (!SecurityUtils.getCurrentPermissions().contains(definition.getPermission())) {
            throw new AccessDeniedException("无权访问控制台凭据：" + definition.getId());
        }
    }

    private String resolveMode() {
        String mode = resolve(MODE_KEY);
        return MODE_FULL.equalsIgnoreCase(mode) ? MODE_FULL : MODE_HINT;
    }

    private String resolve(String configKey) {
        String override = ConfigEnvResolver.override(environment, configKey);
        return override != null ? override : configApplicationService.getConfigValue(configKey);
    }

}
