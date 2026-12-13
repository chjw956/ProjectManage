package com.example.projtrack.notify.channel;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(NotifyProperties.class)
public class NotifyConfig {

    @Bean
    NotificationChannels notificationChannels(NotifyProperties props) {
        return NotificationChannels.from(props);
    }
}
