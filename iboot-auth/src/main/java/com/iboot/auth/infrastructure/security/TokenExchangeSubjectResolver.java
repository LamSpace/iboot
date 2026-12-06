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
import com.iboot.kernel.security.JwtTokenVerifier;
import io.jsonwebtoken.Claims;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 令牌交换的主体令牌解析器。
 *
 * <p>按本项目既有的会话语义校验主体：自包含令牌先验签，再按 {@code pat} 声明区分
 * {@code pat_tokens:<jti>} 与 {@code login_tokens:<jti>}。门户令牌的有效期由共享会话决定，
 * 与资源端一致，不因 JWT 自身过期而拒绝；PAT 额外校验自身过期时间。服务令牌按
 * {@code typ=service} 识别，不查用户会话或 PAT 撤销记录，只校验自身短有效期与
 * {@code client_id}。派生令牌也可作为链式交换的主体，此时受众不参与校验，但派生令牌自身的
 * {@code exp} 必须有效。
 *
 * <p>解析失败统一抛出 {@code invalid_grant}，不区分「令牌不存在」与「已被撤销」，避免
 * 通过交换端点探测会话状态。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class TokenExchangeSubjectResolver {

    private final JwtTokenVerifier tokenVerifier;

    private final RedisTemplate<String, Object> redisTemplate;

    private final Clock clock;

    /**
     * 创建解析器。
     *
     * @param tokenVerifier 令牌验签器
     * @param redisTemplate 共享存储模板
     */
    @Autowired
    public TokenExchangeSubjectResolver(JwtTokenVerifier tokenVerifier,
                                        RedisTemplate<String, Object> redisTemplate) {
        this(tokenVerifier, redisTemplate, Clock.systemDefaultZone());
    }

    /**
     * 创建解析器，并注入可测试的时钟。
     *
     * @param tokenVerifier 令牌验签器
     * @param redisTemplate 共享存储模板
     * @param clock 时钟
     */
    TokenExchangeSubjectResolver(JwtTokenVerifier tokenVerifier,
                                 RedisTemplate<String, Object> redisTemplate,
                                 Clock clock) {
        this.tokenVerifier = tokenVerifier;
        this.redisTemplate = redisTemplate;
        this.clock = clock;
    }

    /**
     * 解析并校验主体令牌。
     *
     * @param subjectToken 主体令牌原文
     * @return 主体快照
     * @throws OAuth2AuthenticationException 令牌签名非法、会话或 PAT 已撤销、PAT 已过期时抛出
     */
    public TokenExchangeSubject resolve(String subjectToken) {
        JwtTokenVerifier.VerifiedToken verified = tokenVerifier.verifyForSubject(subjectToken);
        if (verified == null || verified.legacy()) {
            throw invalidGrant("主体令牌无法验证");
        }
        Claims claims = verified.claims();
        String tokenId = claims.getId();
        String subject = claims.getSubject();
        if (StringUtils.isBlank(tokenId) || StringUtils.isBlank(subject)) {
            throw invalidGrant("主体令牌缺少身份标识");
        }
        boolean pat = isPat(claims);
        boolean service = isService(claims);
        requireDerivedTokenActive(claims);
        if (service) {
            requireServiceActive(claims);
        } else if (pat) {
            requirePatActive(claims, tokenId);
        } else {
            requireSessionActive(tokenId);
        }
        return new TokenExchangeSubject(claims, pat, service, effectivePermissions(claims, pat));
    }

    /**
     * 派生令牌作为主体时，短有效期仍独立生效。
     *
     * <p>门户主体本身按共享会话判定，但链式交换产生的派生令牌已经带有独立 {@code exp}；
     * 不校验会让过期的派生令牌换出新令牌，绕过短有效期约束。
     *
     * @param claims 主体令牌声明
     */
    private void requireDerivedTokenActive(Claims claims) {
        if (claims.get("act") == null) {
            return;
        }
        Date expiration = claims.getExpiration();
        if (expiration == null || expiration.toInstant().isBefore(Instant.now(clock))) {
            throw invalidGrant("主体令牌已过期");
        }
    }

    /**
     * 判断是否为个人访问令牌。
     *
     * @param claims 令牌声明
     * @return PAT 返回 {@code true}
     */
    private boolean isPat(Claims claims) {
        return Boolean.TRUE.equals(claims.get(Constants.PAT_CLAIM, Boolean.class));
    }

    /**
     * 判断是否为服务令牌。
     *
     * @param claims 令牌声明
     * @return 声明 {@code typ=service} 时返回 {@code true}
     */
    private boolean isService(Claims claims) {
        return Constants.SERVICE_TOKEN_TYPE.equals(claims.get(Constants.TOKEN_TYPE, String.class));
    }

    /**
     * 校验服务令牌未过期且主体标识完整。
     *
     * <p>服务令牌不依赖用户会话或 PAT 撤销记录，按自身短有效期与客户端标识失败关闭。
     *
     * @param claims 令牌声明
     */
    private void requireServiceActive(Claims claims) {
        Date expiration = claims.getExpiration();
        if (expiration == null || expiration.toInstant().isBefore(Instant.now(clock))) {
            throw invalidGrant("主体令牌已过期");
        }
        String clientId = claims.get(Constants.CLIENT_ID, String.class);
        String subject = claims.getSubject();
        if (StringUtils.isBlank(clientId) || !("service:" + clientId).equals(subject)) {
            throw invalidGrant("主体令牌缺少服务身份");
        }
    }

    /**
     * 校验 PAT 未过期且撤销记录存在。
     *
     * @param claims 令牌声明
     * @param tokenId 令牌标识
     */
    private void requirePatActive(Claims claims, String tokenId) {
        Date expiration = claims.getExpiration();
        if (expiration == null || expiration.toInstant().isBefore(Instant.now(clock))) {
            throw invalidGrant("主体令牌已过期");
        }
        if (!Boolean.TRUE.equals(redisTemplate.hasKey(Constants.PAT_TOKEN_KEY + tokenId))) {
            throw invalidGrant("主体令牌已撤销");
        }
    }

    /**
     * 校验交互式会话仍然存在。
     *
     * @param tokenId 会话标识
     */
    private void requireSessionActive(String tokenId) {
        if (!Boolean.TRUE.equals(redisTemplate.hasKey(Constants.LOGIN_TOKEN_KEY + tokenId))) {
            throw invalidGrant("主体会话已失效");
        }
    }

    /**
     * 计算主体有效权限。
     *
     * <p>PAT 的有效权限是签发快照与 scope 的交集；门户令牌直接使用权限声明。
     *
     * @param claims 令牌声明
     * @param pat 是否为 PAT
     * @return 去重后的权限集合
     */
    @SuppressWarnings("unchecked")
    private Set<String> effectivePermissions(Claims claims, boolean pat) {
        Object permissionsClaim = claims.get(Constants.PERMISSIONS);
        List<String> permissions = permissionsClaim instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : List.of();
        if (pat) {
            Object scopesClaim = claims.get(Constants.PAT_SCOPES_CLAIM);
            if (scopesClaim instanceof List<?> scopes && !scopes.isEmpty()) {
                Set<String> allowed = new LinkedHashSet<>();
                scopes.forEach(scope -> allowed.add(String.valueOf(scope)));
                return permissions.stream().filter(allowed::contains)
                        .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
            }
        }
        return new LinkedHashSet<>(permissions);
    }

    /**
     * 构造主体校验失败异常。
     *
     * @param description 失败原因
     * @return OAuth2 认证异常
     */
    private OAuth2AuthenticationException invalidGrant(String description) {
        return new OAuth2AuthenticationException(new OAuth2Error("invalid_grant", description, null));
    }
}
