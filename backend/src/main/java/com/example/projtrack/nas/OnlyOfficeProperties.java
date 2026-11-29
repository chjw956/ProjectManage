package com.example.projtrack.nas;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.List;

/**
 * @param serverUrl            OnlyOffice 문서 서버 주소 (브라우저용 api.js)
 * @param callbackHost         문서 서버가 백엔드를 호출할 때 쓰는 주소
 * @param jwtSecret            문서 서버와 공유하는 JWT 비밀키 (HS256, 32바이트 이상). 비어 있으면 문서 서버 요청을 모두 거부한다
 * @param allowedDownloadHosts 저장 콜백의 다운로드 URL로 허용할 호스트. 비어 있으면 serverUrl의 호스트만 허용
 */
@ConfigurationProperties(prefix = "onlyoffice")
public record OnlyOfficeProperties(
    String serverUrl,
    String callbackHost,
    String jwtSecret,
    List<String> allowedDownloadHosts
) {
    public List<String> effectiveDownloadHosts() {
        if (allowedDownloadHosts != null && !allowedDownloadHosts.isEmpty()) {
            return allowedDownloadHosts;
        }
        if (serverUrl == null || serverUrl.isBlank()) {
            return List.of();
        }
        String host = URI.create(serverUrl).getHost();
        return host == null ? List.of() : List.of(host);
    }
}
