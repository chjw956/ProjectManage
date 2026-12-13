package com.example.projtrack.common.logging;

import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 요청 로그 필터 등록: 요청 ID는 보안 체인 앞, 사용자는 보안 체인 뒤 (logging-review.md L-A) */
@Configuration
public class LoggingConfig {

    @Bean
    FilterRegistrationBean<RequestLogFilter> requestLogFilter() {
        var bean = new FilterRegistrationBean<>(new RequestLogFilter());
        bean.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 10);
        return bean;
    }

    @Bean
    FilterRegistrationBean<UserMdcFilter> userMdcFilter() {
        var bean = new FilterRegistrationBean<>(new UserMdcFilter());
        bean.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER + 1);
        return bean;
    }
}
