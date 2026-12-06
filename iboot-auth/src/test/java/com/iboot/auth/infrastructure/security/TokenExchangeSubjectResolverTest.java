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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 令牌交换主体解析的语义测试。
 *
 * <p>覆盖门户会话、PAT、撤销、过期与非法签名；交换协议与令牌签发由 provider 测试覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class TokenExchangeSubjectResolverTest {

    private static final String TOKEN = "subject-token";

    private static final String SESSION_ID = "session-jti";

    private static final Instant NOW = Instant.parse("2026-12-05T00:00:00Z");

    private JwtTokenVerifier tokenVerifier;

    private RedisTemplate<String, Object> redisTemplate;

    private TokenExchangeSubjectResolver resolver;

    @BeforeEach
    void setUp() {
        tokenVerifier = mock(JwtTokenVerifier.class);
        redisTemplate = mock(RedisTemplate.class);
        resolver = new TokenExchangeSubjectResolver(tokenVerifier, redisTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /**
     * 门户令牌：会话存在即有效，权限直接取声明。
     */
    @Test
    @DisplayName("门户令牌按共享会话判定有效")
    void resolvesPortalTokenBySession() {
        Claims claims = claims(false, null);
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));
        when(redisTemplate.hasKey(Constants.LOGIN_TOKEN_KEY + SESSION_ID)).thenReturn(true);

        TokenExchangeSubject subject = resolver.resolve(TOKEN);

        assertThat(subject.pat()).isFalse();
        assertThat(subject.effectivePermissions()).containsExactlyInAnyOrder("user:list", "job:list");
    }

    /**
     * 门户令牌：会话缺失即失效，即使 JWT 自身未过期。
     */
    @Test
    @DisplayName("门户会话已登出时拒绝")
    void rejectsPortalTokenWithoutSession() {
        Claims claims = claims(false, null);
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));
        when(redisTemplate.hasKey(Constants.LOGIN_TOKEN_KEY + SESSION_ID)).thenReturn(false);

        assertThatThrownBy(() -> resolver.resolve(TOKEN))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo("invalid_grant"));
    }

    /**
     * PAT：有效权限取签发快照与 scope 的交集。
     */
    @Test
    @DisplayName("PAT 的有效权限取权限与 scope 的交集")
    void resolvesPatWithEffectiveScopes() {
        Claims claims = claims(true, Date.from(NOW.plusSeconds(3600)));
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));
        when(redisTemplate.hasKey(Constants.PAT_TOKEN_KEY + SESSION_ID)).thenReturn(true);

        TokenExchangeSubject subject = resolver.resolve(TOKEN);

        assertThat(subject.pat()).isTrue();
        assertThat(subject.effectivePermissions()).containsExactly("user:list");
    }

    /**
     * PAT：撤销记录缺失时拒绝。
     */
    @Test
    @DisplayName("PAT 已撤销时拒绝")
    void rejectsRevokedPat() {
        Claims claims = claims(true, Date.from(NOW.plusSeconds(3600)));
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));
        when(redisTemplate.hasKey(Constants.PAT_TOKEN_KEY + SESSION_ID)).thenReturn(false);

        assertThatThrownBy(() -> resolver.resolve(TOKEN))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo("invalid_grant"));
    }

    /**
     * PAT：过期后拒绝。
     */
    @Test
    @DisplayName("PAT 已过期时拒绝")
    void rejectsExpiredPat() {
        Claims claims = claims(true, Date.from(NOW.minusSeconds(1)));
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));

        assertThatThrownBy(() -> resolver.resolve(TOKEN))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo("invalid_grant"));
    }

    /**
     * 无法验签或旧对称签名令牌一律拒绝。
     */
    @Test
    @DisplayName("非法签名与旧令牌被拒绝")
    void rejectsUnverifiableAndLegacyTokens() {
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(null);
        assertThatThrownBy(() -> resolver.resolve(TOKEN))
                .isInstanceOf(OAuth2AuthenticationException.class);

        Claims claims = claims(false, null);
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, true));
        assertThatThrownBy(() -> resolver.resolve(TOKEN))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    /**
     * 派生令牌：会话存在且自身未过期时可以作为链式交换主体。
     */
    @Test
    @DisplayName("派生令牌可按会话与自身有效期作为主体")
    void resolvesDerivedToken() {
        Claims claims = derivedClaims(Date.from(NOW.plusSeconds(60)));
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));
        when(redisTemplate.hasKey(Constants.LOGIN_TOKEN_KEY + SESSION_ID)).thenReturn(true);

        TokenExchangeSubject subject = resolver.resolve(TOKEN);

        assertThat(subject.pat()).isFalse();
        assertThat(subject.effectivePermissions()).containsExactlyInAnyOrder("user:list", "job:list");
    }

    /**
     * 服务令牌不查用户会话，按自身短有效期与客户端标识校验。
     */
    @Test
    @DisplayName("服务令牌不依赖用户会话")
    void resolvesServiceTokenWithoutSession() {
        Claims claims = serviceClaims(Date.from(NOW.plusSeconds(60)));
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));

        TokenExchangeSubject subject = resolver.resolve(TOKEN);

        assertThat(subject.service()).isTrue();
        assertThat(subject.pat()).isFalse();
        assertThat(subject.effectivePermissions()).containsExactlyInAnyOrder("ai:agent:use", "job:log");
        verify(redisTemplate, never()).hasKey(anyString());
    }

    /**
     * 服务令牌过期后拒绝。
     */
    @Test
    @DisplayName("过期服务令牌被拒绝")
    void rejectsExpiredServiceToken() {
        Claims claims = serviceClaims(Date.from(NOW.minusSeconds(1)));
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));

        assertThatThrownBy(() -> resolver.resolve(TOKEN))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo("invalid_grant"));
    }

    /**
     * 服务令牌主体与客户端标识不一致时拒绝。
     */
    @Test
    @DisplayName("服务令牌缺少服务身份时拒绝")
    void rejectsServiceTokenWithoutClientIdentity() {
        Claims claims = serviceClaims(Date.from(NOW.plusSeconds(60)));
        when(claims.getSubject()).thenReturn("7");
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));

        assertThatThrownBy(() -> resolver.resolve(TOKEN))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo("invalid_grant"));
    }

    /**
     * 派生令牌自身过期后不能再换出新令牌。
     */
    @Test
    @DisplayName("过期派生令牌不能再次交换")
    void rejectsExpiredDerivedToken() {
        Claims claims = derivedClaims(Date.from(NOW.minusSeconds(1)));
        when(tokenVerifier.verifyForSubject(TOKEN)).thenReturn(new JwtTokenVerifier.VerifiedToken(claims, false));
        when(redisTemplate.hasKey(Constants.LOGIN_TOKEN_KEY + SESSION_ID)).thenReturn(true);

        assertThatThrownBy(() -> resolver.resolve(TOKEN))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo("invalid_grant"));
    }

    /**
     * 构造派生令牌声明。
     *
     * @param expiration 派生令牌过期时间
     * @return 声明对象
     */
    private Claims derivedClaims(Date expiration) {
        Claims claims = claims(false, null);
        when(claims.get(Constants.ACT)).thenReturn(java.util.Map.of("sub", "iboot-workflow"));
        when(claims.getExpiration()).thenReturn(expiration);
        return claims;
    }

    /**
     * 构造服务令牌声明。
     *
     * @param expiration 服务令牌过期时间
     * @return 声明对象
     */
    private Claims serviceClaims(Date expiration) {
        Claims claims = claims(false, expiration);
        when(claims.get(Constants.TOKEN_TYPE, String.class)).thenReturn(Constants.SERVICE_TOKEN_TYPE);
        when(claims.get(Constants.CLIENT_ID)).thenReturn("iboot-job");
        when(claims.get(Constants.CLIENT_ID, String.class)).thenReturn("iboot-job");
        when(claims.getSubject()).thenReturn("service:iboot-job");
        when(claims.get(Constants.PERMISSIONS)).thenReturn(List.of("ai:agent:use", "job:log"));
        return claims;
    }

    /**
     * 构造主体令牌声明。
     *
     * @param pat 是否为 PAT
     * @param expiration PAT 过期时间；门户令牌为 {@code null}
     * @return 声明对象
     */
    private Claims claims(boolean pat, Date expiration) {
        Claims claims = mock(Claims.class);
        when(claims.getId()).thenReturn(SESSION_ID);
        when(claims.getSubject()).thenReturn("7");
        when(claims.get(Constants.PAT_CLAIM, Boolean.class)).thenReturn(pat);
        when(claims.get(Constants.PERMISSIONS)).thenReturn(List.of("user:list", "job:list"));
        when(claims.get(Constants.PAT_SCOPES_CLAIM)).thenReturn(List.of("user:list"));
        when(claims.getExpiration()).thenReturn(expiration);
        return claims;
    }
}
