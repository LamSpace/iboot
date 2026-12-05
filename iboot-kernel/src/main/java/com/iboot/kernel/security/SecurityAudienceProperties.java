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

package com.iboot.kernel.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 资源服务的安全配置。
 *
 * <p>绑定 {@code iboot.security.*}。{@code audience} 是本服务在令牌受众中的标识，
 * 为空时回退到 {@code spring.application.name}；两者都为空时不校验受众，以兼容测试切片。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@ConfigurationProperties(prefix = "iboot.security")
public class SecurityAudienceProperties {

    /**
     * 本服务的受众标识。
     */
    private String audience = "";

    /**
     * 获取受众标识。
     *
     * @return 受众标识
     */
    public String getAudience() {
        return audience;
    }

    /**
     * 设置受众标识。
     *
     * @param audience 受众标识
     */
    public void setAudience(String audience) {
        this.audience = audience;
    }
}
