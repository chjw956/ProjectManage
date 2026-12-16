package com.example.projtrack.nas;

import com.example.projtrack.auth.CurrentUserProvider;
import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.nas.dto.OnlyOfficeConfigResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * OnlyOffice 연동의 권한·서명 처리 (docs/api.md "NAS 파일·OnlyOffice 접근 권한").
 *
 * <ul>
 *   <li>브라우저: 설정 발급 시 사업 권한 확인 (view → 조회, edit → 쓰기), 설정을 JWT로 서명</li>
 *   <li>문서 서버: 다운로드·저장 콜백은 JWT 서명으로만 허용, 서명된 값만 사용</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OnlyOfficeService {

    private final NasFileRegistry registry;
    private final NasService nasService;
    private final ProjectAccessChecker accessChecker;
    private final OnlyOfficeProperties props;
    private final OnlyOfficeJwt jwt;
    private final com.example.projtrack.history.HistoryRecorder history;
    private final DocumentDownloader downloader;
    private final DocumentSessions sessions;
    private final CurrentUserProvider currentUser;
    private final org.springframework.context.ApplicationEventPublisher events;

    static final String LANG = "ko";
    static final String REGION = "ko-KR";

    /** 브라우저 설정 토큰 유효 시간. 문서 서버는 에디터를 열 때(재접속 포함) 이 토큰을 검증한다. */
    static final Duration CONFIG_TOKEN_TTL = Duration.ofHours(8);

    // -------------------------------------------------------------------------
    // 파일 스트리밍: 호출자 판별
    // -------------------------------------------------------------------------

    /**
     * {@code GET /api/files/stream}의 파일 경로.
     * Bearer 토큰이 있으면 문서 서버 요청으로 보고 서명만 검사한다(실패해도 사용자 권한으로 넘어가지 않음).
     * 없으면 브라우저 요청으로 보고 키가 속한 사업의 조회 권한을 검사한다.
     */
    public Path resolveStreamPath(String key, String authorizationHeader) {
        return OnlyOfficeJwt.bearer(authorizationHeader) != null
            ? pathForDocumentServer(key, authorizationHeader)
            : nasService.openFileForRead(key);
    }

    // -------------------------------------------------------------------------
    // 브라우저: 에디터 설정
    // -------------------------------------------------------------------------

    public OnlyOfficeConfigResponse buildConfig(String key, String mode) {
        NasFileRegistry.Entry entry = requireEntry(key);
        switch (mode) {
            case "edit" -> accessChecker.checkWrite(entry.projectId());
            case "view" -> accessChecker.checkRead(entry.projectId());
            default -> throw new IllegalArgumentException("mode는 view 또는 edit이어야 합니다: " + mode);
        }
        nasService.validatePath(entry.path().toString());

        String filename = entry.path().getFileName().toString();
        String ext = extension(filename);
        String callbackHost = props.callbackHost();

        // document.key = 편집 세션 키 (같은 파일을 연 사람끼리 공유, 저장 완료 후 폐기)
        var document = new OnlyOfficeConfigResponse.Document(
            ext, sessions.keyFor(entry.path(), "edit".equals(mode)), callbackHost + "/api/files/stream?key=" + key, filename);
        var user = currentUser.currentAppUser()
            .map(u -> new OnlyOfficeConfigResponse.User(u.getUsername(), u.getDisplayName()))
            .orElse(null);
        var editorConfig = new OnlyOfficeConfigResponse.EditorConfig(
            mode, callbackHost + "/api/v1/onlyoffice/callback?key=" + key, LANG, REGION, user,
            new OnlyOfficeConfigResponse.Customization(true));
        String documentType = documentType(ext);

        // 문서 서버는 토큰 안의 값으로 설정을 검증한다 → 사용자가 mode를 edit으로 바꿔도 무효
        Map<String, Object> signed = new LinkedHashMap<>();
        signed.put("documentType", documentType);
        signed.put("document", document);
        signed.put("editorConfig", editorConfig);
        String token = jwt.sign(signed, CONFIG_TOKEN_TTL).orElse(null);

        return new OnlyOfficeConfigResponse(documentType, document, editorConfig, token);
    }

    // -------------------------------------------------------------------------
    // 문서 서버: 다운로드
    // -------------------------------------------------------------------------

    /**
     * 문서 서버의 파일 다운로드.
     *
     * <ul>
     *   <li>키를 찾기 전에 토큰부터 검증한다 (인증 없이 키 존재 여부를 알아내지 못하게)</li>
     *   <li>서명된 {@code url}이 반드시 있어야 하고, 그 URL의 {@code key} 파라미터가 요청 키와 정확히 같아야 한다.
     *       브라우저에 내려준 설정 토큰(url이 document 안에 있음)이나 다른 파일용 토큰은 거부된다</li>
     * </ul>
     */
    public Path pathForDocumentServer(String key, String authorizationHeader) {
        Map<String, Object> claims = jwt.verify(OnlyOfficeJwt.bearer(authorizationHeader))
            .orElseThrow(() -> new AccessDeniedException("문서 서버 토큰이 유효하지 않습니다."));
        if (!(claims.get("url") instanceof String url) || !key.equals(queryParam(url, "key"))) {
            throw new AccessDeniedException("토큰의 문서와 요청한 문서가 다릅니다.");
        }
        NasFileRegistry.Entry entry = requireEntry(key);
        nasService.validatePath(entry.path().toString());
        return entry.path();
    }

    /** URL의 쿼리 파라미터 값 (정확히 일치하는 이름만, 없거나 형식 오류면 null). */
    static String queryParam(String url, String name) {
        try {
            String query = URI.create(url).getRawQuery();
            if (query == null) return null;
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0 && pair.substring(0, eq).equals(name)) {
                    return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                }
            }
            return null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // -------------------------------------------------------------------------
    // 문서 서버: 저장 콜백
    // -------------------------------------------------------------------------

    /**
     * 저장 콜백 처리. 서명 검증에 실패하거나 값이 맞지 않으면 false (응답 {"error": 1}).
     * 본문의 서명되지 않은 값은 쓰지 않는다.
     *
     * <p>status (OnlyOffice): 1 편집 중, 2 저장 준비(모두 닫음), 3 저장 오류, 4 변경 없이 닫음,
     * 6 강제 저장(저장 버튼), 7 강제 저장 오류</p>
     */
    public boolean handleCallback(String key, Map<String, Object> body, String authorizationHeader) {
        String token = body != null && body.get("token") instanceof String t
            ? t : OnlyOfficeJwt.bearer(authorizationHeader);
        var claimsOpt = jwt.verify(token);
        if (claimsOpt.isEmpty()) {
            log.warn("OnlyOffice 콜백 거부: 서명 없음 또는 위조 (fileKey={})", key);
            return false;
        }
        Map<String, Object> claims = claimsOpt.get();
        NasFileRegistry.Entry entry = registry.resolve(key);
        if (entry == null) {
            log.warn("OnlyOffice 콜백 거부: 알 수 없는 파일 키 (fileKey={}, 백엔드 재시작 후일 수 있음)", key);
            return false;
        }
        Object docKey = claims.get("key");
        if (!(docKey instanceof String dk) || !sessions.isActive(entry.path(), dk)) {
            log.warn("OnlyOffice 콜백 거부: 현재 편집 세션 키가 아님 (fileKey={}, docKey={})", key, docKey);
            return false;
        }
        int status = claims.get("status") instanceof Number n ? n.intValue() : -1;
        log.info("OnlyOffice 콜백: fileKey={}, status={}, file={}", key, status, entry.path().getFileName());

        return switch (status) {
            case 2 -> {                         // 모두 닫음 → 최종 저장 후 세션 종료
                boolean saved = save(entry, claims);
                if (saved) sessions.close(entry.path(), dk);
                yield saved;
            }
            case 6 -> save(entry, claims);      // 저장 버튼 → 즉시 저장, 세션 유지
            case 4 -> {                         // 변경 없이 닫음
                sessions.close(entry.path(), dk);
                yield true;
            }
            case 3, 7 -> {
                log.warn("OnlyOffice 저장 오류 보고: status={}, fileKey={}", status, key);
                yield true;
            }
            default -> true;                    // 1(편집 중) 등은 처리할 일이 없다
        };
    }

    /** 서명된 콜백의 users(편집기 사용자 id = 로그인 계정). 없으면 빈 문자열 */
    static String editors(Map<String, Object> claims) {
        if (!(claims.get("users") instanceof java.util.List<?> users)) return "";
        return users.stream().filter(java.util.Objects::nonNull).map(Object::toString)
            .map(String::strip).filter(u -> !u.isEmpty()).distinct()
            .collect(java.util.stream.Collectors.joining(","));
    }

    /**
     * 문서 저장을 타임라인 FILE_SAVED(중요도 0)로 남긴다 (logging-review.md L-F). 작성자 = 편집자 계정.
     * 파일은 이미 저장됐으므로 기록이 실패해도 저장 결과는 바꾸지 않는다.
     */
    private void recordSaved(NasFileRegistry.Entry entry, String editors) {
        try {
            history.recordBy(entry.projectId(), "FILE_SAVED", "문서 저장: " + entry.path().getFileName(), null,
                "FILE", null, editors, com.example.projtrack.history.HistoryRecorder.IMPORTANCE_ROUTINE);
        } catch (RuntimeException e) {
            log.warn("OnlyOffice 저장 기록 실패: {} ({})", entry.path().getFileName(), e.getMessage());
        }
    }

    /** 서명된 url에서 저장본을 받아 NAS 파일에 쓴다. */
    private boolean save(NasFileRegistry.Entry entry, Map<String, Object> claims) {
        if (!(claims.get("url") instanceof String url)) {
            log.warn("OnlyOffice 콜백 거부: 저장본 url 없음");
            return false;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (uri.getHost() == null || !props.effectiveDownloadHosts().contains(uri.getHost())) {
            log.warn("OnlyOffice 콜백 거부: 허용되지 않은 다운로드 호스트 {} (onlyoffice.allowed-download-hosts 확인)",
                uri.getHost());
            return false;
        }
        nasService.validatePath(entry.path().toString());

        byte[] bytes;
        try {
            bytes = downloader.download(uri);
        } catch (RestClientException e) {
            // 시간 초과·4xx·5xx: 500 대신 {"error":1}로 응답해 문서 서버가 실패로 인식하게 한다
            log.warn("OnlyOffice 저장본 다운로드 실패: {} ({})", uri, e.getMessage());
            return false;
        }
        if (bytes == null) {
            return false;
        }
        try {
            Files.write(entry.path(), bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            String editors = editors(claims);
            log.info("OnlyOffice 저장 완료: {} ({} bytes, 편집자 {})", entry.path(), bytes.length, editors);
            recordSaved(entry, editors);
            // 증적 색인 갱신 (slice-evidence-qa.md §A). 색인이 꺼져 있으면 아무것도 하지 않는다
            events.publishEvent(new com.example.projtrack.docqa.event.DocSourceChangedEvent(entry.projectId()));
            return true;
        } catch (IOException e) {
            log.error("OnlyOffice 저장본 쓰기 실패: {}", entry.path(), e);
            return false;
        }
    }

    // -------------------------------------------------------------------------

    private NasFileRegistry.Entry requireEntry(String key) {
        NasFileRegistry.Entry entry = registry.resolve(key);
        if (entry == null) {
            throw new NoSuchElementException("File key not found: " + key);
        }
        return entry;
    }

    static String extension(String filename) {
        return filename.contains(".") ? filename.substring(filename.lastIndexOf('.') + 1).toLowerCase() : "";
    }

    private static String documentType(String ext) {
        return switch (ext) {
            case "xlsx", "xls", "csv", "ods" -> "cell";
            case "docx", "doc", "odt", "rtf", "txt" -> "word";
            case "pptx", "ppt", "odp" -> "slide";
            case "pdf" -> "pdf";
            default -> "word";
        };
    }
}
