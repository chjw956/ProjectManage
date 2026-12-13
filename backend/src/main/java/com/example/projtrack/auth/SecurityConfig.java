package com.example.projtrack.auth;

import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.integration.IntegrationAuthFilter;
import com.example.projtrack.integration.IntegrationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.http.SessionCreationPolicy;
import jakarta.servlet.http.HttpServletRequest;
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
@EnableConfigurationProperties(IntegrationProperties.class)
public class SecurityConfig {

    /**
     * 연동 API (/api/integration/**, slice-integration.md §A). 모든 프로필에서 같은 체인을 먼저 탄다.
     * 서비스 토큰 + 요청 사용자 헤더로만 인증하고, local의 X-Dev-User는 이 경로에서 쓰지 않는다.
     */
    @Bean
    @Order(1)
    SecurityFilterChain integrationSecurity(HttpSecurity http, IntegrationProperties props,
                                            AppUserRepository userRepo) throws Exception {
        http
            .securityMatcher("/api/integration/**")
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(new IntegrationAuthFilter(props, userRepo), UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth.anyRequest().authenticated());
        return http.build();
    }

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
     * <p>OnlyOffice 문서 서버 요청은 사용자 세션이 없으므로 Spring Security 인증을 열고 애플리케이션에서 JWT 서명을 검사한다.</p>
     * <ul>
     *   <li>저장 콜백: 문서 서버만 호출하므로 항상 열어 둔다</li>
     *   <li>파일 스트리밍: <b>Bearer 토큰이 있는 요청(문서 서버)만</b> 연다. 브라우저 요청은 그대로 인증을 요구해
     *       자격 증명이 없으면 401 + 로그인 요청(WWW-Authenticate)을 받는다 (PDF 미리보기 iframe)</li>
     * </ul>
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
                    "/api/v1/onlyoffice/callback"
                ).permitAll()
                .requestMatchers(SecurityConfig::isDocumentServerStream).permitAll()
                .anyRequest().authenticated()
            )
            .httpBasic(Customizer.withDefaults());
        return http.build();
    }

    /** /api/files/stream + Authorization: Bearer → 문서 서버 요청 (서명 검증은 OnlyOfficeService) */
    static boolean isDocumentServerStream(HttpServletRequest request) {
        String auth = request.getHeader("Authorization");
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return "/api/files/stream".equals(path) && auth != null && auth.startsWith("Bearer ");
    }
}
