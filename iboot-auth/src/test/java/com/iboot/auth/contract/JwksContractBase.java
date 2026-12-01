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

package com.iboot.auth.contract;

import com.iboot.auth.application.service.AuthApplicationService;
import com.iboot.auth.infrastructure.config.ApiVersionConfig;
import com.iboot.auth.infrastructure.security.AuthorizationServerConfig;
import com.iboot.auth.interfaces.controller.AuthController;
import com.iboot.kernel.security.KernelSecurityAutoConfiguration;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import io.restassured.module.mockmvc.RestAssuredMockMvc;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;

/**
 * 授权服务器 JWKS 契约验证基类。
 *
 * <p>由 Spring Cloud Contract 生成的 JWKS 提供者测试继承。使用最小授权服务器配置启动真实的
 * {@code /oauth2/jwks} 端点，签名密钥来自测试资源中的固定 RSA JWK，因此契约可以断言确定的
 * {@code kid}、{@code n} 与 {@code e}。不连接数据库、Redis，也不启用登录或令牌签发流程。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@WebMvcTest(controllers = AuthController.class,
        excludeAutoConfiguration = KernelSecurityAutoConfiguration.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE, classes = AuthorizationServerConfig.class))
@Import({ApiVersionConfig.class, JwksContractBase.JwksTestConfig.class})
public abstract class JwksContractBase {

    /**
     * 认证应用服务；仅为切片装配提供占位，JWKS 契约不使用它。
     */
    @MockitoBean
    protected AuthApplicationService authApplicationService;

    /**
     * 契约测试使用的 MockMvc。
     */
    @Autowired
    protected MockMvc mockMvc;

    /**
     * 把 MockMvc 交给 RestAssured，供生成的测试发起请求。
     */
    @BeforeEach
    protected void setUpMockMvc() {
        RestAssuredMockMvc.mockMvc(mockMvc);
    }

    /**
     * 最小授权服务器配置。
     */
    @TestConfiguration
    @EnableWebSecurity
    static class JwksTestConfig {

        /**
         * 只暴露授权服务器端点，并允许所有请求进入。
         *
         * @param http 安全配置
         * @return 过滤链
         * @throws Exception 配置失败时抛出
         */
        @Bean
        SecurityFilterChain authorizationServerFilterChain(final HttpSecurity http) throws Exception {
            OAuth2AuthorizationServerConfigurer configurer = new OAuth2AuthorizationServerConfigurer();
            http.securityMatcher(configurer.getEndpointsMatcher());
            http.apply(configurer);
            http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
            return http.build();
        }

        /**
         * 从测试资源加载固定 RSA 签名密钥。
         *
         * @return 公钥集来源
         * @throws Exception 读取或解析密钥失败时抛出
         */
        @Bean
        JWKSource<SecurityContext> jwkSource() throws Exception {
            String json = new String(new ClassPathResource("jwks/test-rsa-key.json")
                    .getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return new ImmutableJWKSet<>(new JWKSet(RSAKey.parse(json)));
        }

        /**
         * 授权服务器设置。
         *
         * @return 授权服务器设置
         */
        @Bean
        AuthorizationServerSettings authorizationServerSettings() {
            return AuthorizationServerSettings.builder().issuer("http://localhost").build();
        }

        /**
         * 内存客户端仓库。
         *
         * @return 客户端仓库
         */
        @Bean
        RegisteredClientRepository registeredClientRepository() {
            RegisteredClient client = RegisteredClient.withId("test")
                    .clientId("test")
                    .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("http://localhost/callback")
                    .build();
            return new InMemoryRegisteredClientRepository(client);
        }

        /**
         * 内存授权记录存储。
         *
         * @return 授权记录存储
         */
        @Bean
        OAuth2AuthorizationService authorizationService() {
            return new InMemoryOAuth2AuthorizationService();
        }

        /**
         * 内存授权同意存储。
         *
         * @return 授权同意存储
         */
        @Bean
        OAuth2AuthorizationConsentService authorizationConsentService() {
            return new InMemoryOAuth2AuthorizationConsentService();
        }
    }
}
