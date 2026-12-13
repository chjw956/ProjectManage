package com.example.projtrack.integration;

import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 연동 API 클라이언트 (slice-integration.md §A, 결정 I-2). 토큰 원문은 저장하지 않고 SHA-256 16진수만 둔다.
 *
 * @param webBaseUrl 응답에 넣을 화면 링크의 앞부분 (예: https://projtrack.intra)
 */
@ConfigurationProperties(prefix = "integration")
public record IntegrationProperties(String webBaseUrl, List<Client> clients) {

    public static final String READ = "read";
    public static final String WRITE_EVENTS = "write-events";
    public static final String WRITE_WEEKLY = "write-weekly";

    public IntegrationProperties {
        webBaseUrl = webBaseUrl == null ? "" : webBaseUrl.replaceAll("/+$", "");
        clients = clients == null ? List.of() : List.copyOf(clients);
    }

    public record Client(String id, String tokenSha256, Set<String> scopes) {
        public Client {
            scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
        }
    }
}
