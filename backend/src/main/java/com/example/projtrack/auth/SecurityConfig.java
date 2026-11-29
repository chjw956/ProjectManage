package com.example.projtrack.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * local 프로필: 모든 요청을 개발 사용자로 자동 인증.
     * 기본 사용자는 {@code local.dev-user}(시드의 PM), {@code X-Dev-User} 헤더로 전환 가능.
     * 사업 권한은 ProjectAccessChecker가 시드 데이터 기준으로 실제 검사한다.
     */
    @Bean
    @Profile("local")
    SecurityFilterChain localSecurity(HttpSecurity http,
                                      @Value("${local.dev-user:kminj}") String devUser) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .addFilterBefore(new LocalDevUserFilter(devUser), UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    /**
     * local 외 프로필: springdoc·actuator health는 공개, 나머지는 인증 필요.
     * X-Dev-User 헤더를 읽는 필터가 없으므로 헤더는 무시된다.
     *
     * <p>OnlyOffice 문서 서버가 호출하는 두 경로는 사용자 세션이 없으므로 Spring Security 인증을 열고,
     * 애플리케이션에서 검사한다: 사용자 요청은 사업 권한, 문서 서버 요청은 JWT 서명.</p>
     * TODO: AD/LDAP SSO로 교체 예정.
     */
    @Bean
    @Profile("!local")
    SecurityFilterChain defaultSecurity(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/v3/api-docs/**",
                    "/swagger-ui/**",
                    "/swagger-ui.html",
                    "/actuator/health",
                    "/api/files/stream",
                    "/api/v1/onlyoffice/callback"
                ).permitAll()
                .anyRequest().authenticated()
            )
            .httpBasic(Customizer.withDefaults());
        return http.build();
    }
}
