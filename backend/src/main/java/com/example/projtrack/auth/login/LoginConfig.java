package com.example.projtrack.auth.login;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

@Slf4j
@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class LoginConfig {

    /** auth.mode에 따른 디렉터리. none이면 null(로그인 503) */
    @Bean
    LoginDirectory loginDirectory(AuthProperties props, Environment env) {
        return switch (props.effectiveMode()) {
            case "ldap" -> new LoginDirectory(new AdDirectoryAuthenticator(props.ldap()));
            case "fake" -> {
                if (env.acceptsProfiles(Profiles.of("prod"))) {
                    throw new IllegalStateException("auth.mode=fake는 prod 프로필에서 쓸 수 없습니다");
                }
                log.warn("로그인: 가짜 디렉터리(auth.mode=fake) — 개발·테스트 전용");
                yield new LoginDirectory(new FakeDirectoryAuthenticator(props.fakeUsers()));
            }
            case "none" -> new LoginDirectory(null);
            default -> throw new IllegalStateException("알 수 없는 auth.mode: " + props.mode());
        };
    }

    @Bean
    LoginThrottle loginThrottle(AuthProperties props) {
        return props.throttle();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /** 디렉터리 구현 감싸기 (없을 수 있다) */
    public record LoginDirectory(DirectoryAuthenticator authenticator) {}
}
