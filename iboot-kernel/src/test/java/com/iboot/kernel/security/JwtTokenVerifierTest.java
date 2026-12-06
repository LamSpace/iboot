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

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 令牌校验器的双栈语义测试。
 *
 * <p>覆盖自包含令牌、旧令牌、双栈关闭后拒绝旧令牌、非法令牌四种分支。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class JwtTokenVerifierTest {

    private static final String SECRET = "iboot-admin-secret-key-for-jwt-token-generation-minimum-256-bits";

    private KeyPair keyPair;

    private JwkSetProvider jwkSetProvider;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
        jwkSetProvider = mock(JwkSetProvider.class);
        when(jwkSetProvider.resolve("k1")).thenReturn(keyPair.getPublic());
    }

    /**
     * 自包含令牌按公钥验签，并标记为非旧令牌。
     */
    @Test
    void acceptsSelfContainedToken() {
        JwtTokenVerifier.VerifiedToken verified = verifier(true).verify(rsaToken());

        assertThat(verified).isNotNull();
        assertThat(verified.legacy()).isFalse();
        assertThat(verified.claims().getSubject()).isEqualTo("7");
        assertThat(verified.claims().getId()).isEqualTo("jti-1");
    }

    /**
     * 双栈开启时旧令牌仍可校验。
     */
    @Test
    void acceptsLegacyTokenWhenEnabled() {
        JwtTokenVerifier.VerifiedToken verified = verifier(true).verify(hmacToken());

        assertThat(verified).isNotNull();
        assertThat(verified.legacy()).isTrue();
    }

    /**
     * 双栈关闭后旧令牌抛出可识别的版本停用异常。
     */
    @Test
    void rejectsLegacyTokenWhenRetired() {
        JwtTokenVerifier verifier = verifier(false);

        assertThatThrownBy(() -> verifier.verify(hmacToken()))
                .isInstanceOf(TokenVersionRetiredException.class);
    }

    /**
     * 非法令牌返回 null，由过滤器交给后续安全组件处理。
     */
    @Test
    void returnsNullForMalformedToken() {
        assertThat(verifier(true).verify("not-a-jwt")).isNull();
    }

    /**
     * 受众匹配时放行。
     */
    @Test
    void acceptsTokenWithMatchingAudience() {
        JwtTokenVerifier.VerifiedToken verified = verifier(true, "iboot-system")
                .verify(rsaToken("iboot-system"));

        assertThat(verified).isNotNull();
    }

    /**
     * 受众不匹配时拒绝。
     */
    @Test
    void rejectsTokenWithOtherAudience() {
        assertThat(verifier(true, "iboot-file").verify(rsaToken("iboot-system"))).isNull();
    }

    /**
     * 主体验签模式跳过受众校验，供链式令牌交换使用。
     */
    @Test
    void subjectVerificationSkipsAudienceCheck() {
        JwtTokenVerifier verifier = verifier(true, "iboot-file");

        assertThat(verifier.verify(rsaToken("iboot-system"))).isNull();
        assertThat(verifier.verifyForSubject(rsaToken("iboot-system"))).isNotNull();
    }

    /**
     * 存量令牌没有受众声明时保持兼容。
     */
    @Test
    void acceptsTokenWithoutAudience() {
        assertThat(verifier(true, "iboot-file").verify(rsaToken(null))).isNotNull();
    }

    /**
     * 过期令牌同样受受众约束。
     */
    @Test
    void rejectsExpiredTokenWithOtherAudience() {
        assertThat(verifier(true, "iboot-file").verify(expiredRsaToken("iboot-system"))).isNull();
    }

    /**
     * 存量登录令牌带有授权服务器写入的客户端受众时，不参与受众校验。
     */
    @Test
    void ignoresAudienceForNonDerivedToken() {
        assertThat(verifier(true, "iboot-file").verify(portalToken()))
                .isNotNull();
    }

    /**
     * 服务令牌即使没有 act，也必须校验受众。
     */
    @Test
    void validatesAudienceForServiceToken() {
        assertThat(verifier(true, "iboot-ai").verify(serviceToken("iboot-ai"))).isNotNull();
        assertThat(verifier(true, "iboot-job").verify(serviceToken("iboot-ai"))).isNull();
    }

    private JwtTokenVerifier verifier(boolean legacyEnabled) {
        return new JwtTokenVerifier(SECRET, jwkSetProvider, legacyEnabled);
    }

    private JwtTokenVerifier verifier(boolean legacyEnabled, String audience) {
        return new JwtTokenVerifier(SECRET, jwkSetProvider, legacyEnabled, audience);
    }

    private String rsaToken() {
        return rsaToken(null);
    }

    private String rsaToken(String audience) {
        var builder = Jwts.builder()
                .id("jti-1")
                .subject("7")
                .header().keyId("k1").and()
                .claim("username", "tester")
                .claim("act", java.util.Map.of("sub", "iboot-ai"));
        if (audience != null) {
            builder.audience().add(audience).and();
        }
        return builder.signWith(keyPair.getPrivate(), Jwts.SIG.RS256).compact();
    }

    private String portalToken() {
        return Jwts.builder()
                .id("jti-portal")
                .subject("7")
                .header().keyId("k1").and()
                .audience().add("iboot-portal").and()
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    private String serviceToken(String audience) {
        return Jwts.builder()
                .id("jti-service")
                .subject("service:iboot-job")
                .header().keyId("k1").and()
                .audience().add(audience).and()
                .claim(Constants.TOKEN_TYPE, Constants.SERVICE_TOKEN_TYPE)
                .claim(Constants.CLIENT_ID, "iboot-job")
                .claim(Constants.USER_ID, Constants.SYSTEM_USER_ID)
                .expiration(new java.util.Date(System.currentTimeMillis() + 60_000))
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    private String expiredRsaToken(String audience) {
        return Jwts.builder()
                .id("jti-expired")
                .subject("7")
                .header().keyId("k1").and()
                .audience().add(audience).and()
                .claim("act", java.util.Map.of("sub", "iboot-ai"))
                .expiration(new java.util.Date(System.currentTimeMillis() - 1000))
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    private String hmacToken() {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject("7")
                .claim("userId", 7L)
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }
}
