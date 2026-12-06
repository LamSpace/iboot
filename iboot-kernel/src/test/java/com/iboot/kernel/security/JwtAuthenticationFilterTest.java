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
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 资源服务器过滤器的语义测试。
 *
 * <p>用模拟的 Redis 覆盖「放行 / 建立上下文 / 拒绝」三类分支；真实会话与滑动续期由
 * {@link JwtAuthenticationFilterRedisTest} 覆盖。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class JwtAuthenticationFilterTest {

    private static final String SECRET = "iboot-admin-secret-key-for-jwt-token-generation-minimum-256-bits";

    private JwtTokenUtil jwtTokenUtil;

    private RedisTemplate<String, Object> redisTemplate;

    private ValueOperations<String, Object> valueOperations;

    private SecurityWhitelistProperties whitelistProperties;

    private JwkSetProvider jwkSetProvider;

    private KeyPair keyPair;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        jwtTokenUtil = new JwtTokenUtil(SECRET, 1800L);
        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        whitelistProperties = new SecurityWhitelistProperties();
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
        jwkSetProvider = mock(JwkSetProvider.class);
        when(jwkSetProvider.resolve("k1")).thenReturn(keyPair.getPublic());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    /**
     * 白名单路径不读取会话，直接放行。
     */
    @Test
    void passesWhitelistedPathWithoutReadingSession() throws Exception {
        whitelistProperties.setWhitelist(List.of("/actuator/**"));
        FilterChain chain = mock(FilterChain.class);

        filter().doFilter(request("/actuator/health", null), new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        org.mockito.Mockito.verify(chain).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    /**
     * 未携带令牌时放行，由后续安全组件决定是否拒绝。
     */
    @Test
    void passesRequestWithoutToken() throws Exception {
        FilterChain chain = mock(FilterChain.class);

        filter().doFilter(request("/api/user/list", null), new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        org.mockito.Mockito.verify(chain).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    /**
     * 签名非法的令牌不建立认证上下文，也不报错。
     */
    @Test
    void ignoresTokenWithInvalidSignature() throws Exception {
        FilterChain chain = mock(FilterChain.class);

        filter().doFilter(request("/api/user/list", "not-a-jwt"), new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    /**
     * 会话已失效（Redis 中无记录）时不建立认证上下文。
     */
    @Test
    void ignoresTokenWithoutSession() throws Exception {
        when(valueOperations.get(anyString())).thenReturn(null);
        FilterChain chain = mock(FilterChain.class);

        filter().doFilter(request("/api/user/list", validToken()), new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    /**
     * 有效令牌与会话应建立认证上下文。
     */
    @Test
    void authenticatesWhenSessionExists() throws Exception {
        when(valueOperations.get(anyString()))
                .thenReturn(Map.of("userId", 7L, "username", "tester", "permissions", List.of("user:list")));

        filter().doFilter(request("/api/user/list", validToken()), new MockHttpServletResponse(),
                mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityUtils.getCurrentUserId()).isEqualTo(7L);
    }

    /**
     * 读取会话时抛异常应返回 401，且响应体是统一信封。
     */
    @Test
    void returnsUnauthorizedEnvelopeWhenRedisFails() throws Exception {
        when(valueOperations.get(anyString())).thenThrow(new IllegalStateException("redis down"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter().doFilter(request("/api/user/list", validToken()), response, mock(FilterChain.class));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("\"code\":401").contains("\"message\"");
    }

    private JwtAuthenticationFilter filter() {
        return filter(true);
    }

    private JwtAuthenticationFilter filter(boolean legacyEnabled) {
        JwtTokenVerifier verifier = new JwtTokenVerifier(SECRET, jwkSetProvider, legacyEnabled);
        return new JwtAuthenticationFilter(verifier, redisTemplate, new JwtSecurityConfig(), whitelistProperties);
    }

    /**
     * 自包含令牌在会话未被撤销时应建立认证上下文。
     */
    @Test
    void authenticatesStatelessTokenWhenSessionExists() throws Exception {
        when(valueOperations.get(anyString()))
                .thenReturn(Map.of("userId", 7L, "username", "tester"));

        filter().doFilter(request("/api/user/list", rsaToken()), new MockHttpServletResponse(),
                mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityUtils.getCurrentUserId()).isEqualTo(7L);
        assertThat(SecurityUtils.getCurrentUsername()).isEqualTo("tester");
    }

    /**
     * 会话被撤销（共享存储中无记录）时，自包含令牌不建立认证上下文。
     */
    @Test
    void ignoresStatelessTokenWithoutSession() throws Exception {
        when(valueOperations.get(anyString())).thenReturn(null);

        filter().doFilter(request("/api/user/list", rsaToken()), new MockHttpServletResponse(),
                mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    /**
     * 双栈关闭后旧令牌返回 401 与可识别的业务状态码。
     */
    @Test
    void returnsVersionRetiredCodeWhenLegacyDisabled() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter(false).doFilter(request("/api/user/list", validToken()), response, mock(FilterChain.class));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("\"code\":" + Constants.TOKEN_VERSION_RETIRED);
    }

    /**
     * 派生令牌超过自身有效期后，即使来源会话仍存在也不建立认证上下文。
     */
    @Test
    void ignoresExpiredDerivedTokenEvenWhenSessionExists() throws Exception {
        when(valueOperations.get(anyString()))
                .thenReturn(Map.of("userId", 7L, "username", "tester"));

        filter().doFilter(request("/api/user/list", derivedToken(new Date(System.currentTimeMillis() - 1000))),
                new MockHttpServletResponse(), mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    /**
     * 有效期内的派生令牌正常建立认证上下文。
     */
    @Test
    void authenticatesValidDerivedToken() throws Exception {
        when(valueOperations.get(anyString()))
                .thenReturn(Map.of("userId", 7L, "username", "tester"));

        filter().doFilter(request("/api/user/list", derivedToken(new Date(System.currentTimeMillis() + 60_000))),
                new MockHttpServletResponse(), mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityUtils.getCurrentUserId()).isEqualTo(7L);
        @SuppressWarnings("unchecked")
        Map<String, Object> principal = (Map<String, Object>) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal();
        assertThat(principal).containsEntry(Constants.ACT, Map.of("sub", "iboot-ai"));
    }

    /**
     * 服务令牌不查用户会话，直接建立服务主体上下文。
     */
    @Test
    void authenticatesServiceTokenWithoutSession() throws Exception {
        filter().doFilter(request("/internal/agent-triggers/runs", serviceToken(
                        new Date(System.currentTimeMillis() + 60_000))),
                new MockHttpServletResponse(), mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityUtils.getCurrentUserId()).isEqualTo(Constants.SYSTEM_USER_ID);
        assertThat(SecurityUtils.isServicePrincipal()).isTrue();
        assertThat(SecurityUtils.getCurrentClientId()).isEqualTo("iboot-job");
    }

    /**
     * 服务令牌不能访问用户面向的接口。
     */
    @Test
    void rejectsServiceTokenOnUserApi() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter().doFilter(request("/api/user/list", serviceToken(
                        new Date(System.currentTimeMillis() + 60_000))), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        org.mockito.Mockito.verify(chain, org.mockito.Mockito.never())
                .doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    /**
     * 过期服务令牌不建立认证上下文。
     */
    @Test
    void ignoresExpiredServiceToken() throws Exception {
        filter().doFilter(request("/internal/agent-triggers/runs", serviceToken(
                        new Date(System.currentTimeMillis() - 1000))),
                new MockHttpServletResponse(), mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    /**
     * 普通自包含令牌不按 JWT 自身过期时间拒绝，仍由共享会话决定有效期。
     */
    @Test
    void ignoresJwtExpirationForNonDerivedToken() throws Exception {
        when(valueOperations.get(anyString()))
                .thenReturn(Map.of("userId", 7L, "username", "tester"));

        filter().doFilter(request("/api/user/list", expiredStatelessToken()), new MockHttpServletResponse(),
                mock(FilterChain.class));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> principal = (Map<String, Object>) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal();
        assertThat(principal).doesNotContainKey(Constants.ACT);
    }

    private MockHttpServletRequest request(String path, String token) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        if (token != null) {
            request.addHeader("Authorization", "Bearer " + token);
        }
        return request;
    }

    private String validToken() {
        return jwtTokenUtil.createToken(Map.of("userId", 7L));
    }

    private String rsaToken() {
        return Jwts.builder()
                .id("jti-1")
                .subject("7")
                .header().keyId("k1").and()
                .claim("username", "tester")
                .claim(Constants.PERMISSIONS, List.of("user:list"))
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    private String derivedToken(Date expiration) {
        return Jwts.builder()
                .id("jti-1")
                .subject("7")
                .header().keyId("k1").and()
                .claim("username", "tester")
                .claim(Constants.PERMISSIONS, List.of("user:list"))
                .claim("act", Map.of("sub", "iboot-ai"))
                .expiration(expiration)
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    private String serviceToken(Date expiration) {
        return Jwts.builder()
                .id("jti-service")
                .subject("service:iboot-job")
                .header().keyId("k1").and()
                .audience().add("iboot-ai").and()
                .claim(Constants.TOKEN_TYPE, Constants.SERVICE_TOKEN_TYPE)
                .claim(Constants.CLIENT_ID, "iboot-job")
                .claim(Constants.USER_ID, Constants.SYSTEM_USER_ID)
                .claim("username", "iboot-job")
                .claim(Constants.PERMISSIONS, List.of("ai:agent:use"))
                .expiration(expiration)
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    private String expiredStatelessToken() {
        return Jwts.builder()
                .id("jti-1")
                .subject("7")
                .header().keyId("k1").and()
                .claim("username", "tester")
                .claim(Constants.PERMISSIONS, List.of("user:list"))
                .expiration(new Date(System.currentTimeMillis() - 1000))
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }
}
