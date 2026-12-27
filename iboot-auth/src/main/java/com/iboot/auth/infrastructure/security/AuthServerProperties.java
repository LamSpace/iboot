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

package com.iboot.auth.infrastructure.security;

import com.iboot.kernel.security.SessionKeys;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 授权服务器配置。
 *
 * <p>绑定 {@code iboot.auth.server.*}：签发者地址、门户客户端登记信息与签名密钥文件位置。
 * 客户端登记放在配置中而不建库表，避免扩大认证服务对共享库的写入边界。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@ConfigurationProperties(prefix = "iboot.auth.server")
public class AuthServerProperties {

    /**
     * 令牌中的签发者地址，必须等于浏览器访问授权服务器所用的地址。
     */
    private String issuer = "http://localhost:8088";

    /**
     * 门户客户端的客户端标识。
     */
    private String clientId = "iboot-portal";

    /**
     * 门户客户端的展示名称。
     */
    private String clientName = "iBoot Portal";

    /**
     * 开发者 CLI 的客户端标识。
     *
     * <p>该客户端同样使用授权码 + PKCE；其会话通过独立的 {@code cli} 客户端类型
     * 在线映射参与在线名单，不驱逐门户会话。
     */
    private String cliClientId = "iboot-cli";

    /**
     * 注册客户端标识到客户端类型的映射。
     *
     * <p>默认映射门户为 {@code web}、CLI 为 {@code cli}，并预留小程序 {@code miniapp}；
     * 可通过 {@code iboot.auth.server.client-types.*} 覆盖或追加。未登记的客户端回退为
     * 清洗后的客户端标识。
     */
    private Map<String, String> clientTypes = defaultClientTypes();

    /**
     * 开发者 CLI 的展示名称。
     */
    private String cliClientName = "iBoot CLI";

    /**
     * 开发者 CLI 允许的 loopback 回调地址。
     */
    private List<String> cliRedirectUris =
            new ArrayList<>(List.of("http://127.0.0.1:8765/callback"));

    /**
     * 允许的回调地址。
     */
    private List<String> redirectUris = new ArrayList<>(List.of("http://localhost:5173/callback"));

    /**
     * 登出后允许跳转的地址。
     */
    private List<String> postLogoutRedirectUris = new ArrayList<>(List.of("http://localhost:5173/login"));

    /**
     * 访问令牌有效期（分钟）。
     */
    private long accessTokenMinutes = 30L;

    /**
     * 刷新令牌有效期（分钟），与共享会话的闲置超时保持一致。
     */
    private long refreshTokenMinutes = 30L;

    /**
     * 签名私钥文件路径；为空时在启动阶段生成临时密钥。
     *
     * <p>临时密钥在重启后更换：已签发令牌在资源服务的公钥缓存仍可验签，但多实例部署必须
     * 配置同一份密钥文件。
     */
    private String jwkKeyFile;

    /**
     * 登录页展示的系统名称。
     */
    private String brandName = "iBoot";

    /**
     * 门户地址，用于登录页的回跳链接与注册入口。
     */
    private String portalUrl = "http://localhost:5173";

    /**
     * RFC 8693 令牌交换配置。
     */
    private TokenExchange tokenExchange = new TokenExchange();

    /**
     * 获取签发者地址。
     *
     * @return 签发者地址
     */
    public String getIssuer() {
        return issuer;
    }

    /**
     * 设置签发者地址。
     *
     * @param issuer 签发者地址
     */
    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    /**
     * 获取客户端标识。
     *
     * @return 客户端标识
     */
    public String getClientId() {
        return clientId;
    }

    /**
     * 设置客户端标识。
     *
     * @param clientId 客户端标识
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    /**
     * 获取客户端展示名称。
     *
     * @return 客户端展示名称
     */
    public String getClientName() {
        return clientName;
    }

    /**
     * 设置客户端展示名称。
     *
     * @param clientName 客户端展示名称
     */
    public void setClientName(String clientName) {
        this.clientName = clientName;
    }

    /**
     * 获取开发者 CLI 的客户端标识。
     *
     * @return CLI 客户端标识
     */
    public String getCliClientId() {
        return cliClientId;
    }

    /**
     * 设置开发者 CLI 的客户端标识。
     *
     * @param cliClientId CLI 客户端标识
     */
    public void setCliClientId(String cliClientId) {
        this.cliClientId = cliClientId;
    }

    /**
     * 获取开发者 CLI 的展示名称。
     *
     * @return CLI 展示名称
     */
    public String getCliClientName() {
        return cliClientName;
    }

    /**
     * 设置开发者 CLI 的展示名称。
     *
     * @param cliClientName CLI 展示名称
     */
    public void setCliClientName(String cliClientName) {
        this.cliClientName = cliClientName;
    }

    /**
     * 获取注册客户端到客户端类型的映射。
     *
     * @return 客户端标识到客户端类型的映射
     */
    public Map<String, String> getClientTypes() {
        return clientTypes;
    }

    /**
     * 设置注册客户端到客户端类型的映射。
     *
     * @param clientTypes 客户端标识到客户端类型的映射；为 {@code null} 时恢复默认映射
     */
    public void setClientTypes(Map<String, String> clientTypes) {
        this.clientTypes = clientTypes != null ? clientTypes : defaultClientTypes();
    }

    /**
     * 解析注册客户端对应的客户端类型。
     *
     * <p>命中 {@link #getClientTypes()} 时取映射值；未命中或未登记客户端标识时回退为
     * 清洗后的客户端标识，非法字符或空白统一归一为 {@code other}。
     *
     * @param clientId 注册客户端标识，可为 {@code null}
     * @return 客户端类型
     */
    public String clientTypeOf(String clientId) {
        if (clientId != null && clientTypes != null) {
            String mapped = clientTypes.get(clientId);
            if (mapped != null) {
                return SessionKeys.normalizeClientType(mapped);
            }
        }
        return SessionKeys.normalizeClientType(clientId);
    }

    private static Map<String, String> defaultClientTypes() {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("iboot-portal", SessionKeys.WEB);
        defaults.put("iboot-cli", SessionKeys.CLI);
        defaults.put("iboot-miniapp", SessionKeys.MINIAPP);
        return defaults;
    }

    /**
     * 获取开发者 CLI 允许的回调地址。
     *
     * @return CLI 回调地址列表
     */
    public List<String> getCliRedirectUris() {
        return cliRedirectUris;
    }

    /**
     * 设置开发者 CLI 允许的回调地址。
     *
     * @param cliRedirectUris CLI 回调地址列表
     */
    public void setCliRedirectUris(List<String> cliRedirectUris) {
        this.cliRedirectUris = cliRedirectUris;
    }

    /**
     * 获取允许的回调地址。
     *
     * @return 回调地址列表
     */
    public List<String> getRedirectUris() {
        return redirectUris;
    }

    /**
     * 设置允许的回调地址。
     *
     * @param redirectUris 回调地址列表
     */
    public void setRedirectUris(List<String> redirectUris) {
        this.redirectUris = redirectUris;
    }

    /**
     * 获取登出后允许跳转的地址。
     *
     * @return 登出跳转地址列表
     */
    public List<String> getPostLogoutRedirectUris() {
        return postLogoutRedirectUris;
    }

    /**
     * 设置登出后允许跳转的地址。
     *
     * @param postLogoutRedirectUris 登出跳转地址列表
     */
    public void setPostLogoutRedirectUris(List<String> postLogoutRedirectUris) {
        this.postLogoutRedirectUris = postLogoutRedirectUris;
    }

    /**
     * 获取访问令牌有效期。
     *
     * @return 有效期（分钟）
     */
    public long getAccessTokenMinutes() {
        return accessTokenMinutes;
    }

    /**
     * 设置访问令牌有效期。
     *
     * @param accessTokenMinutes 有效期（分钟）
     */
    public void setAccessTokenMinutes(long accessTokenMinutes) {
        this.accessTokenMinutes = accessTokenMinutes;
    }

    /**
     * 获取刷新令牌有效期。
     *
     * @return 有效期（分钟）
     */
    public long getRefreshTokenMinutes() {
        return refreshTokenMinutes;
    }

    /**
     * 设置刷新令牌有效期。
     *
     * @param refreshTokenMinutes 有效期（分钟）
     */
    public void setRefreshTokenMinutes(long refreshTokenMinutes) {
        this.refreshTokenMinutes = refreshTokenMinutes;
    }

    /**
     * 获取签名私钥文件路径。
     *
     * @return 私钥文件路径，未配置时为 {@code null}
     */
    public String getJwkKeyFile() {
        return jwkKeyFile;
    }

    /**
     * 设置签名私钥文件路径。
     *
     * @param jwkKeyFile 私钥文件路径
     */
    public void setJwkKeyFile(String jwkKeyFile) {
        this.jwkKeyFile = jwkKeyFile;
    }

    /**
     * 获取登录页展示的系统名称。
     *
     * @return 系统名称
     */
    public String getBrandName() {
        return brandName;
    }

    /**
     * 设置登录页展示的系统名称。
     *
     * @param brandName 系统名称
     */
    public void setBrandName(String brandName) {
        this.brandName = brandName;
    }

    /**
     * 获取门户地址。
     *
     * @return 门户地址
     */
    public String getPortalUrl() {
        return portalUrl;
    }

    /**
     * 设置门户地址。
     *
     * @param portalUrl 门户地址
     */
    public void setPortalUrl(String portalUrl) {
        this.portalUrl = portalUrl;
    }

    /**
     * 获取令牌交换配置。
     *
     * @return 令牌交换配置
     */
    public TokenExchange getTokenExchange() {
        return tokenExchange;
    }

    /**
     * 设置令牌交换配置。
     *
     * @param tokenExchange 令牌交换配置
     */
    public void setTokenExchange(TokenExchange tokenExchange) {
        this.tokenExchange = tokenExchange;
    }

    /**
     * RFC 8693 令牌交换配置。
     *
     * <p>调用方以机密客户端身份请求交换；密钥为空时该客户端不会被登记，交换请求随之失败关闭。
     */
    public static class TokenExchange {

        /**
         * 派生令牌有效期（分钟），同时受主体令牌剩余有效期约束。
         */
        private long accessTokenMinutes = 5L;

        /**
         * 调用方客户端配置，键为客户端标识。
         */
        private Map<String, ExchangeClient> clients = new LinkedHashMap<>();

        /**
         * 服务主体客户端配置，键为客户端标识；只有登记在此的客户端才能获取服务令牌。
         */
        private Map<String, ServiceClient> serviceClients = new LinkedHashMap<>();

        /**
         * 允许的最长 {@code act} 调用链节点数，默认 3。
         */
        private int maxActDepth = 3;

        /**
         * 获取派生令牌有效期。
         *
         * @return 有效期（分钟）
         */
        public long getAccessTokenMinutes() {
            return accessTokenMinutes;
        }

        /**
         * 设置派生令牌有效期。
         *
         * @param accessTokenMinutes 有效期（分钟）
         */
        public void setAccessTokenMinutes(long accessTokenMinutes) {
            this.accessTokenMinutes = accessTokenMinutes;
        }

        /**
         * 获取调用方客户端配置。
         *
         * @return 客户端标识到配置的映射
         */
        public Map<String, ExchangeClient> getClients() {
            return clients;
        }

        /**
         * 设置调用方客户端配置。
         *
         * @param clients 客户端标识到配置的映射
         */
        public void setClients(Map<String, ExchangeClient> clients) {
            this.clients = clients;
        }

        /**
         * 获取服务主体客户端配置。
         *
         * @return 客户端标识到服务主体配置的映射
         */
        public Map<String, ServiceClient> getServiceClients() {
            return serviceClients;
        }

        /**
         * 设置服务主体客户端配置。
         *
         * @param serviceClients 客户端标识到服务主体配置的映射
         */
        public void setServiceClients(Map<String, ServiceClient> serviceClients) {
            this.serviceClients = serviceClients;
        }

        /**
         * 获取最长 {@code act} 调用链节点数。
         *
         * @return 最大节点数
         */
        public int getMaxActDepth() {
            return maxActDepth;
        }

        /**
         * 设置最长 {@code act} 调用链节点数。
         *
         * @param maxActDepth 最大节点数
         */
        public void setMaxActDepth(int maxActDepth) {
            this.maxActDepth = maxActDepth;
        }
    }

    /**
     * 令牌交换调用方客户端配置。
     */
    public static class ExchangeClient {

        /**
         * 客户端密钥；为空时不登记该客户端。
         */
        private String secret;

        /**
         * 允许请求的受众集合。
         */
        private List<String> audiences = new ArrayList<>();

        /**
         * 是否允许把带 {@code act} 的派生令牌作为主体继续交换。
         */
        private boolean allowDerivedSubject;

        /**
         * 是否允许把服务令牌作为主体继续交换。
         */
        private boolean allowServiceSubject;

        /**
         * 获取客户端密钥。
         *
         * @return 客户端密钥
         */
        public String getSecret() {
            return secret;
        }

        /**
         * 设置客户端密钥。
         *
         * @param secret 客户端密钥
         */
        public void setSecret(String secret) {
            this.secret = secret;
        }

        /**
         * 获取允许请求的受众集合。
         *
         * @return 受众集合
         */
        public List<String> getAudiences() {
            return audiences;
        }

        /**
         * 设置允许请求的受众集合。
         *
         * @param audiences 受众集合
         */
        public void setAudiences(List<String> audiences) {
            this.audiences = audiences;
        }

        /**
         * 获取是否允许派生令牌作为主体。
         *
         * @return 允许时返回 {@code true}
         */
        public boolean isAllowDerivedSubject() {
            return allowDerivedSubject;
        }

        /**
         * 设置是否允许派生令牌作为主体。
         *
         * @param allowDerivedSubject 是否允许
         */
        public void setAllowDerivedSubject(boolean allowDerivedSubject) {
            this.allowDerivedSubject = allowDerivedSubject;
        }

        /**
         * 获取是否允许服务令牌作为主体。
         *
         * @return 允许时返回 {@code true}
         */
        public boolean isAllowServiceSubject() {
            return allowServiceSubject;
        }

        /**
         * 设置是否允许服务令牌作为主体。
         *
         * @param allowServiceSubject 是否允许
         */
        public void setAllowServiceSubject(boolean allowServiceSubject) {
            this.allowServiceSubject = allowServiceSubject;
        }
    }

    /**
     * 服务主体客户端配置。
     *
     * <p>服务客户端只登记 {@code client_credentials}，使用短有效期与受限 scope；密钥为空时
     * 不登记该客户端，获取服务令牌随之失败关闭。
     */
    public static class ServiceClient {

        /**
         * 客户端密钥；为空时不登记该客户端。
         */
        private String secret;

        /**
         * 服务令牌允许的目标受众。
         */
        private List<String> audiences = new ArrayList<>();

        /**
         * 服务令牌允许请求的 scope。
         */
        private List<String> scopes = new ArrayList<>();

        /**
         * 服务令牌有效期（分钟），默认 5 分钟。
         */
        private long tokenMinutes = 5L;

        /**
         * 获取客户端密钥。
         *
         * @return 客户端密钥
         */
        public String getSecret() {
            return secret;
        }

        /**
         * 设置客户端密钥。
         *
         * @param secret 客户端密钥
         */
        public void setSecret(String secret) {
            this.secret = secret;
        }

        /**
         * 获取允许的目标受众。
         *
         * @return 受众集合
         */
        public List<String> getAudiences() {
            return audiences;
        }

        /**
         * 设置允许的目标受众。
         *
         * @param audiences 受众集合
         */
        public void setAudiences(List<String> audiences) {
            this.audiences = audiences;
        }

        /**
         * 获取允许的 scope。
         *
         * @return scope 集合
         */
        public List<String> getScopes() {
            return scopes;
        }

        /**
         * 设置允许的 scope。
         *
         * @param scopes scope 集合
         */
        public void setScopes(List<String> scopes) {
            this.scopes = scopes;
        }

        /**
         * 获取服务令牌有效期。
         *
         * @return 有效期（分钟）
         */
        public long getTokenMinutes() {
            return tokenMinutes;
        }

        /**
         * 设置服务令牌有效期。
         *
         * @param tokenMinutes 有效期（分钟）
         */
        public void setTokenMinutes(long tokenMinutes) {
            this.tokenMinutes = tokenMinutes;
        }
    }
}
