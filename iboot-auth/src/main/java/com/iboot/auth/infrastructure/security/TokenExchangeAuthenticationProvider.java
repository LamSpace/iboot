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

import com.iboot.kernel.security.Constants;
import io.jsonwebtoken.Claims;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AccessTokenAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenExchangeAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * RFC 8693 令牌交换 provider。
 *
 * <p>复用授权服务器的客户端认证结果，按「客户端 → 受众白名单」签发收窄后的派生令牌。
 * 与内置 provider 不同，主体令牌按本项目共享会话与 PAT 撤销记录校验，不依赖内存授权记录，
 * 因此同时支持门户令牌、PAT 与多实例部署。
 *
 * <p>派生令牌复用主体 {@code jti}，使登出、强制下线与 PAT 撤销立即生效；通过 {@code act}
 * 声明标识调用方，通过 {@code aud} 限定受众，通过 {@code permissions} 限定权限。允许链式
 * 交换的调用方可以把带 {@code act} 的派生令牌继续作为主体，新调用方嵌套在最外层。服务令牌
 * 也可作为主体，但必须由 {@code allow-service-subject} 显式允许；派生令牌保留服务身份与
 * {@code uid=0}，不复制用户昵称、部门或角色。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class TokenExchangeAuthenticationProvider implements AuthenticationProvider {

    private static final Logger log = LoggerFactory.getLogger(TokenExchangeAuthenticationProvider.class);

    private static final String ACCESS_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:access_token";

    private static final String JWT_TOKEN_TYPE = "urn:ietf:params:oauth:token-type:jwt";

    private static final String COUNTER_NAME = "iboot.token.exchange";

    private final TokenExchangeSubjectResolver subjectResolver;

    private final JwtEncoder jwtEncoder;

    private final AuthServerProperties properties;

    private final MeterRegistry meterRegistry;

    /**
     * 创建 provider。
     *
     * @param subjectResolver 主体解析器
     * @param jwtEncoder 令牌编码器
     * @param properties 授权服务器配置
     * @param meterRegistry 指标注册表
     */
    public TokenExchangeAuthenticationProvider(TokenExchangeSubjectResolver subjectResolver,
                                               JwtEncoder jwtEncoder,
                                               AuthServerProperties properties,
                                               MeterRegistry meterRegistry) {
        this.subjectResolver = subjectResolver;
        this.jwtEncoder = jwtEncoder;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
    }

    /**
     * 处理令牌交换请求。
     *
     * @param authentication 交换请求认证对象
     * @return 派生令牌的认证结果
     * @throws AuthenticationException 客户端、主体、受众或 scope 校验失败时抛出
     */
    @Override
    public Authentication authenticate(Authentication authentication) {
        OAuth2TokenExchangeAuthenticationToken request =
                (OAuth2TokenExchangeAuthenticationToken) authentication;
        OAuth2ClientAuthenticationToken client = authenticatedClient(request);
        RegisteredClient registeredClient = client.getRegisteredClient();
        String caller = registeredClient.getClientId();
        Set<String> audiences = request.getAudiences() == null ? Set.of() : request.getAudiences();
        try {
            requireExchangeGrant(registeredClient);
            AuthServerProperties.ExchangeClient clientConfig = requireAllowedAudiences(caller, audiences);
            requireTokenTypes(request);
            String subjectToken = request.getSubjectToken();
            if (StringUtils.isBlank(subjectToken)) {
                throw error("invalid_request", "缺少主体令牌");
            }
            TokenExchangeSubject subject = subjectResolver.resolve(subjectToken);
            requireDerivedSubjectAllowed(clientConfig, subject);
            Set<String> requestedScopes = request.getScopes() == null ? Set.of() : request.getScopes();
            Set<String> granted = intersect(subject.effectivePermissions(), requestedScopes);
            Instant issuedAt = Instant.now();
            Instant expiresAt = expiresAt(subject, issuedAt);
            String tokenValue = issueToken(subject, caller, audiences, granted, issuedAt, expiresAt);
            OAuth2AccessToken accessToken = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,
                    tokenValue, issuedAt, expiresAt, granted);
            record(caller, audiences, "success");
            log.info("令牌交换成功 caller={} userId={} audiences={} scopes={}",
                    caller, subject.claims().get(Constants.USER_ID), audiences, granted);
            return new OAuth2AccessTokenAuthenticationToken(registeredClient, client, accessToken, null,
                    Map.of("issued_token_type", ACCESS_TOKEN_TYPE));
        } catch (OAuth2AuthenticationException e) {
            record(caller, audiences, e.getError().getErrorCode());
            log.warn("令牌交换失败 caller={} audiences={} reason={}",
                    caller, audiences, e.getError().getDescription());
            throw e;
        } catch (RuntimeException e) {
            record(caller, audiences, "server_error");
            log.error("令牌交换异常 caller={}", caller, e);
            throw e;
        }
    }

    /**
     * 仅支持 token exchange 认证对象。
     *
     * @param authentication 认证对象类型
     * @return 支持时返回 {@code true}
     */
    @Override
    public boolean supports(Class<?> authentication) {
        return OAuth2TokenExchangeAuthenticationToken.class.isAssignableFrom(authentication);
    }

    /**
     * 取出已通过认证的客户端。
     *
     * @param authentication 交换请求
     * @return 客户端认证对象
     */
    private OAuth2ClientAuthenticationToken authenticatedClient(Authentication authentication) {
        if (authentication.getPrincipal() instanceof OAuth2ClientAuthenticationToken client
                && client.isAuthenticated()) {
            return client;
        }
        throw error("invalid_client", "客户端未通过认证");
    }

    /**
     * 要求客户端登记了 token exchange 授权类型。
     *
     * @param registeredClient 客户端登记信息
     */
    private void requireExchangeGrant(RegisteredClient registeredClient) {
        if (!registeredClient.getAuthorizationGrantTypes().contains(AuthorizationGrantType.TOKEN_EXCHANGE)) {
            throw error("unauthorized_client", "客户端未登记 token exchange 授权类型");
        }
    }

    /**
     * 校验调用方请求的受众在白名单内。
     *
     * @param caller 调用方客户端标识
     * @param audiences 请求的受众
     * @return 调用方配置
     */
    private AuthServerProperties.ExchangeClient requireAllowedAudiences(String caller, Set<String> audiences) {
        if (audiences.isEmpty()) {
            throw error("invalid_request", "缺少目标受众");
        }
        AuthServerProperties.ExchangeClient config =
                properties.getTokenExchange().getClients().get(caller);
        if (config == null || config.getAudiences() == null
                || !config.getAudiences().containsAll(audiences)) {
            throw error("invalid_target", "请求的受众不在允许范围内");
        }
        return config;
    }

    /**
     * 校验派生令牌作为主体的链式交换。
     *
     * <p>只有显式允许的调用方可以使用服务令牌或带 {@code act} 的派生令牌；调用链节点数不得
     * 超过配置上限，避免任意服务把交换链路无限延长。
     *
     * @param clientConfig 调用方客户端配置
     * @param subject      主体快照
     */
    private void requireDerivedSubjectAllowed(AuthServerProperties.ExchangeClient clientConfig,
                                              TokenExchangeSubject subject) {
        if (subject.service() && !clientConfig.isAllowServiceSubject()) {
            throw error("unauthorized_client", "客户端不允许使用服务令牌作为主体");
        }
        Object act = subject.claims().get("act");
        if (act == null) {
            return;
        }
        if (!clientConfig.isAllowDerivedSubject()) {
            throw error("unauthorized_client", "客户端不允许使用派生令牌作为主体");
        }
        int maxDepth = Math.max(1, properties.getTokenExchange().getMaxActDepth());
        if (actDepth(act) > maxDepth) {
            throw error("invalid_grant", "act 调用链超过最大深度");
        }
    }

    /**
     * 计算 {@code act} 调用链的节点数。
     *
     * @param act 最外层 act 声明
     * @return 节点数；非 Map 结构按 1 层处理
     */
    private int actDepth(Object act) {
        int depth = 0;
        Object current = act;
        while (current instanceof Map<?, ?> map && depth < 32) {
            depth++;
            current = map.get("act");
        }
        return Math.max(1, depth);
    }

    /**
     * 校验请求的令牌类型。
     *
     * @param request 交换请求
     */
    private void requireTokenTypes(OAuth2TokenExchangeAuthenticationToken request) {
        String subjectTokenType = request.getSubjectTokenType();
        if (!ACCESS_TOKEN_TYPE.equals(subjectTokenType) && !JWT_TOKEN_TYPE.equals(subjectTokenType)) {
            throw error("invalid_request", "不支持的主体令牌类型");
        }
        String requestedTokenType = request.getRequestedTokenType();
        if (requestedTokenType != null && !ACCESS_TOKEN_TYPE.equals(requestedTokenType)
                && !JWT_TOKEN_TYPE.equals(requestedTokenType)) {
            throw error("invalid_request", "不支持的请求令牌类型");
        }
    }

    /**
     * 计算实际授予的权限。
     *
     * <p>任一所请求权限不在主体有效权限内即整笔拒绝，避免签发部分授权。
     *
     * @param effective 主体有效权限
     * @param requested 请求的 scope
     * @return 授予的权限集合
     */
    private Set<String> intersect(Set<String> effective, Set<String> requested) {
        if (!effective.containsAll(requested)) {
            throw error("invalid_scope", "请求的权限超出主体有效权限");
        }
        return new LinkedHashSet<>(requested);
    }

    /**
     * 计算派生令牌过期时间。
     *
     * <p>门户令牌的有效期由共享会话决定，与资源端一致，不按 JWT 自身 {@code exp} 截断；
     * PAT 则不得超过其剩余有效期。
     *
     * @param subject 主体快照
     * @param issuedAt 签发时间
     * @return 过期时间
     */
    private Instant expiresAt(TokenExchangeSubject subject, Instant issuedAt) {
        Instant configured = issuedAt.plusSeconds(
                properties.getTokenExchange().getAccessTokenMinutes() * 60);
        if (subject.pat() || subject.service()) {
            Date subjectExpiration = subject.claims().getExpiration();
            if (subjectExpiration == null) {
                throw error("invalid_grant", "主体令牌缺少过期时间");
            }
            Instant subjectExpiresAt = subjectExpiration.toInstant();
            if (subjectExpiresAt.isBefore(configured)) {
                configured = subjectExpiresAt;
            }
        }
        if (!configured.isAfter(issuedAt)) {
            throw error("invalid_grant", "主体令牌已过期");
        }
        return configured;
    }

    /**
     * 签发派生令牌。
     *
     * @param subject 主体快照
     * @param caller 调用方客户端标识
     * @param audiences 目标受众
     * @param granted 授予的权限
     * @param issuedAt 签发时间
     * @param expiresAt 过期时间
     * @return 令牌原文
     */
    private String issueToken(TokenExchangeSubject subject, String caller, Set<String> audiences,
                              Set<String> granted, Instant issuedAt, Instant expiresAt) {
        Claims claims = subject.claims();
        JwtClaimsSet.Builder builder = JwtClaimsSet.builder()
                .issuer(properties.getIssuer())
                .subject(claims.getSubject())
                .id(claims.getId())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .audience(new ArrayList<>(audiences))
                .claim(Constants.PERMISSIONS, new ArrayList<>(granted))
                .claim("scope", String.join(" ", granted))
                .claim("act", actClaim(claims, caller));
        if (subject.service()) {
            copyClaim(builder, claims, Constants.TOKEN_TYPE);
            copyClaim(builder, claims, Constants.CLIENT_ID);
            copyClaim(builder, claims, Constants.USER_ID);
            copyClaim(builder, claims, "username");
        } else {
            copyClaim(builder, claims, Constants.USER_ID);
            copyClaim(builder, claims, "username");
            copyClaim(builder, claims, "nickname");
            copyClaim(builder, claims, Constants.DEPT_ID);
            copyClaim(builder, claims, Constants.ROLES);
            copyClaim(builder, claims, "sid");
        }
        if (subject.pat()) {
            builder.claim(Constants.PAT_CLAIM, true);
            if (!granted.isEmpty()) {
                builder.claim(Constants.PAT_SCOPES_CLAIM, new ArrayList<>(granted));
            }
        }
        return jwtEncoder.encode(JwtEncoderParameters.from(builder.build())).getTokenValue();
    }

    /**
     * 构造 {@code act} 声明，链式交换时保留既有调用链。
     *
     * @param claims 主体令牌声明
     * @param caller 当前调用方
     * @return act 声明
     */
    private Map<String, Object> actClaim(Claims claims, String caller) {
        Map<String, Object> act = new LinkedHashMap<>();
        act.put("sub", caller);
        Object existing = claims.get("act");
        if (existing != null) {
            act.put("act", existing);
        }
        return act;
    }

    /**
     * 复制非空声明。
     *
     * @param builder 声明构造器
     * @param claims 主体声明
     * @param name 声明名
     */
    private void copyClaim(JwtClaimsSet.Builder builder, Claims claims, String name) {
        Object value = claims.get(name);
        if (value != null) {
            builder.claim(name, value);
        }
    }

    /**
     * 记录交换结果指标。
     *
     * @param caller 调用方
     * @param audiences 目标受众
     * @param result 结果
     */
    private void record(String caller, Set<String> audiences, String result) {
        Counter.builder(COUNTER_NAME)
                .description("令牌交换次数")
                .tags("caller", caller,
                        "audience", String.join(",", audiences),
                        "result", result)
                .register(meterRegistry)
                .increment();
    }

    /**
     * 构造 OAuth2 认证失败异常。
     *
     * @param errorCode 错误码
     * @param description 错误描述
     * @return 认证失败异常
     */
    private OAuth2AuthenticationException error(String errorCode, String description) {
        return new OAuth2AuthenticationException(new OAuth2Error(errorCode, description, null));
    }
}
