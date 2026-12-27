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

import com.iboot.auth.application.service.CredentialAuthenticator;
import com.iboot.auth.domain.model.AuthUser;
import com.iboot.kernel.security.Constants;
import com.iboot.kernel.security.SessionKeys;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 访问令牌定制器。
 *
 * <p>把用户标识、用户名、昵称、部门、角色与权限写入令牌声明，使资源服务无需读取共享会话
 * 即可完成鉴权；同时以授权记录 ID 作为令牌 {@code jti}，把会话写入共享 Redis 作为撤销与
 * 在线名单。交互式客户端统一写入按 {@code userId + clientType} 隔离的在线映射；
 * {@code client_credentials} 请求走独立分支，只写入服务主体声明与受限 scope，
 * 不写用户会话或在线名单。
 *
 * <p>{@code jti} 在同一个登录会话内保持稳定：刷新令牌时沿用同一授权记录，因此不会产生
 * 孤儿会话，在线用户列表也只显示一条记录。
 *
 * <p>独占会话在授权码换取令牌时按同客户端类型执行；刷新令牌时只续期并更新当前类型的
 * 在线映射，不驱逐自身或其他客户端类型。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class PortalTokenCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    private final RedisTemplate<String, Object> redisTemplate;

    private final CredentialAuthenticator credentialAuthenticator;

    private final AuthServerProperties properties;

    /**
     * 创建令牌定制器。
     *
     * @param redisTemplate 共享会话 Redis 模板
     * @param credentialAuthenticator 凭据认证器，用于读取会话配置与独占会话策略
     * @param properties 授权服务器配置，用于解析注册客户端对应的客户端类型
     */
    public PortalTokenCustomizer(RedisTemplate<String, Object> redisTemplate,
                                 CredentialAuthenticator credentialAuthenticator,
                                 AuthServerProperties properties) {
        this.redisTemplate = redisTemplate;
        this.credentialAuthenticator = credentialAuthenticator;
        this.properties = properties;
    }

    /**
     * 定制访问令牌声明，并写入共享会话。
     *
     * @param context 令牌编码上下文
     */
    @Override
    public void customize(JwtEncodingContext context) {
        if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
            return;
        }
        if (AuthorizationGrantType.CLIENT_CREDENTIALS.equals(context.getAuthorizationGrantType())) {
            customizeServiceToken(context);
            return;
        }
        PortalUserPrincipal principal = resolvePrincipal(context);
        if (principal == null) {
            return;
        }
        OAuth2Authorization authorization = context.getAuthorization();
        String sessionId = authorization != null ? authorization.getId() : null;
        if (sessionId == null) {
            return;
        }

        AuthUser user = principal.user();
        context.getClaims()
                .id(sessionId)
                .subject(String.valueOf(user.id()))
                .claim("userId", user.id())
                .claim("username", user.username())
                .claim("nickname", user.nickname())
                .claim("deptId", user.deptId())
                .claim(Constants.ROLES, principal.roles())
                .claim(Constants.PERMISSIONS, principal.permissions())
                .claim("sid", sessionId);

        RegisteredClient registeredClient = context.getRegisteredClient();
        String clientType = properties.clientTypeOf(
                registeredClient == null ? null : registeredClient.getClientId());
        boolean newLogin = AuthorizationGrantType.AUTHORIZATION_CODE.equals(context.getAuthorizationGrantType());
        if (newLogin) {
            credentialAuthenticator.evictPreviousSession(user.id(), clientType);
        }
        writeSession(sessionId, principal, clientType);
    }

    /**
     * 定制服务令牌声明。
     *
     * <p>服务令牌只携带服务主体声明与受限 scope，不写在线会话、不写用户昵称、部门或角色；
     * {@code uid=0} 仅用于兼容非空用户列，授权判断必须读取 {@code principalType}。
     *
     * @param context 令牌编码上下文
     */
    private void customizeServiceToken(JwtEncodingContext context) {
        RegisteredClient client = context.getRegisteredClient();
        if (client == null) {
            return;
        }
        AuthServerProperties.ServiceClient config =
                properties.getTokenExchange().getServiceClients().get(client.getClientId());
        if (config == null) {
            return;
        }
        Set<String> scopes = context.getAuthorizedScopes();
        if (scopes == null) {
            scopes = Set.of();
        }
        context.getClaims()
                .id(UUID.randomUUID().toString())
                .subject("service:" + client.getClientId())
                .claim(Constants.TOKEN_TYPE, Constants.SERVICE_TOKEN_TYPE)
                .claim(Constants.CLIENT_ID, client.getClientId())
                .claim(Constants.USER_ID, Constants.SYSTEM_USER_ID)
                .claim("username", client.getClientId())
                .claim(Constants.PERMISSIONS, new ArrayList<>(scopes))
                .claim("scope", String.join(" ", scopes))
                .audience(new ArrayList<>(config.getAudiences()));
    }

    /**
     * 从认证上下文或授权记录中解析用户主体。
     *
     * <p>刷新令牌时当前的 {@code principal} 是客户端，用户主体保存在授权记录中。
     *
     * @param context 令牌编码上下文
     * @return 用户主体；无法确定时返回 {@code null}
     */
    private PortalUserPrincipal resolvePrincipal(JwtEncodingContext context) {
        PortalUserPrincipal principal = asPortalUser(context.getPrincipal());
        if (principal != null) {
            return principal;
        }
        OAuth2Authorization authorization = context.getAuthorization();
        if (authorization == null) {
            return null;
        }
        return asPortalUser(authorization.getAttribute(Principal.class.getName()));
    }

    /**
     * 把对象转换为用户主体。
     *
     * @param candidate 认证对象或主体对象
     * @return 用户主体；类型不匹配时返回 {@code null}
     */
    private PortalUserPrincipal asPortalUser(Object candidate) {
        if (candidate instanceof PortalUserPrincipal portalUserPrincipal) {
            return portalUserPrincipal;
        }
        if (candidate instanceof Authentication authentication
                && authentication.getPrincipal() instanceof PortalUserPrincipal portalUserPrincipal) {
            return portalUserPrincipal;
        }
        return null;
    }

    /**
     * 写入共享会话与按客户端类型隔离的在线映射。
     *
     * <p>会话记录保存 {@code clientType}，在线映射写入
     * {@code online_token:<userId>:<clientType>}；新写入不再产生旧版无类型在线键。
     *
     * @param sessionId 会话标识
     * @param principal 用户主体
     * @param clientType 解析后的客户端类型
     */
    private void writeSession(String sessionId, PortalUserPrincipal principal, String clientType) {
        AuthUser user = principal.user();
        Map<String, Object> session = new HashMap<>();
        session.put(Constants.USER_ID, user.id());
        session.put(Constants.CLIENT_TYPE, SessionKeys.normalizeClientType(clientType));
        session.put("username", user.username());
        session.put(Constants.PERMISSIONS, principal.permissions());
        session.put(Constants.ROLES, principal.roles());
        session.put("loginIp", principal.loginIp());
        session.put("browser", principal.browser());
        session.put("os", principal.os());
        session.put("loginTime", principal.loginTime().toString());
        session.put("deptId", user.deptId());
        session.put("nickname", user.nickname());

        long sessionTimeoutMinutes = credentialAuthenticator.sessionTimeoutMinutes();
        redisTemplate.opsForValue().set(Constants.LOGIN_TOKEN_KEY + sessionId, session,
                sessionTimeoutMinutes, TimeUnit.MINUTES);
        redisTemplate.opsForValue().set(SessionKeys.onlineTokenKey(user.id(), clientType), sessionId,
                sessionTimeoutMinutes, TimeUnit.MINUTES);
    }
}
