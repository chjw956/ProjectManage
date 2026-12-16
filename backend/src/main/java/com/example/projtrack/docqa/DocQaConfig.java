package com.example.projtrack.docqa;

import com.example.projtrack.docqa.extract.TextExtraction;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableConfigurationProperties(DocQaProperties.class)
public class DocQaConfig {

    @Bean
    TextExtraction textExtraction(DocQaProperties props) {
        return new TextExtraction(props.index().timeout(), props.index().maxChars());
    }

    /** 색인 작업 스레드 (추출·계기 처리). {@code docqa.async=false}면 호출한 스레드에서 바로 (테스트) */
    @Bean
    @Qualifier("docqaExecutor")
    TaskExecutor docqaExecutor(DocQaProperties props) {
        if (!props.async()) return new SyncTaskExecutor();
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        int n = Math.max(1, props.index().workers());
        ex.setCorePoolSize(n);
        ex.setMaxPoolSize(n);
        ex.setQueueCapacity(1000);
        ex.setThreadNamePrefix("docqa-");
        ex.setDaemon(true);
        ex.initialize();
        return ex;
    }
}
