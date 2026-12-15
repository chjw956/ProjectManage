package com.example.projtrack.notify.channel;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableConfigurationProperties(NotifyProperties.class)
public class NotifyConfig {

    @Bean
    NotificationChannels notificationChannels(NotifyProperties props) {
        return NotificationChannels.from(props);
    }

    /**
     * 커밋 뒤 발송용 스레드 (slice-notify.md §K). SMTP가 느려도 요청 응답을 붙잡지 않게 한다.
     * 대기열이 차서 못 맡긴 건은 대기(PENDING)로 남고 5분 재시도 배치가 보낸다.
     * {@code notify.dispatch.async=false}면 커밋한 스레드에서 바로 보낸다 (테스트용).
     */
    @Bean(name = "notifyExecutor", destroyMethod = "")
    TaskExecutor notifyExecutor(@Value("${notify.dispatch.async:true}") boolean async) {
        if (!async) return new SyncTaskExecutor();
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(2);
        ex.setMaxPoolSize(2);
        ex.setQueueCapacity(1000);
        ex.setThreadNamePrefix("notify-");
        ex.setWaitForTasksToCompleteOnShutdown(true);
        ex.setAwaitTerminationSeconds(30);
        ex.initialize();
        return ex;
    }
}
