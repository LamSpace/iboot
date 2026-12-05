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

package com.iboot.kernel.security.exchange;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 令牌交换客户端配置。
 *
 * <p>绑定 {@code iboot.security.token-exchange.*}。默认关闭，避免单元测试切片在未配置认证
 * 服务时发起网络调用；启用后各服务只持有自己的客户端标识与密钥。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@ConfigurationProperties(prefix = "iboot.security.token-exchange")
public class TokenExchangeProperties {

    /**
     * 是否启用令牌交换；关闭时交换一律失败关闭。
     */
    private boolean enabled = false;

    /**
     * 调用方客户端标识，缺省使用服务名。
     */
    private String clientId = "";

    /**
     * 调用方客户端密钥。
     */
    private String clientSecret = "";

    /**
     * 认证服务基地址，经注册中心按服务名寻址。
     */
    private String authBaseUrl = "https://iboot-auth";

    /**
     * 获取是否启用。
     *
     * @return 启用时返回 {@code true}
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 设置是否启用。
     *
     * @param enabled 是否启用
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * 获取调用方客户端标识。
     *
     * @return 客户端标识
     */
    public String getClientId() {
        return clientId;
    }

    /**
     * 设置调用方客户端标识。
     *
     * @param clientId 客户端标识
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    /**
     * 获取调用方客户端密钥。
     *
     * @return 客户端密钥
     */
    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * 设置调用方客户端密钥。
     *
     * @param clientSecret 客户端密钥
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    /**
     * 获取认证服务基地址。
     *
     * @return 认证服务基地址
     */
    public String getAuthBaseUrl() {
        return authBaseUrl;
    }

    /**
     * 设置认证服务基地址。
     *
     * @param authBaseUrl 认证服务基地址
     */
    public void setAuthBaseUrl(String authBaseUrl) {
        this.authBaseUrl = authBaseUrl;
    }
}
