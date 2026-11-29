package com.example.projtrack.nas;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.nas.dto.OnlyOfficeConfigResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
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
    private final DocumentDownloader downloader;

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

        var document = new OnlyOfficeConfigResponse.Document(
            ext, key, callbackHost + "/api/files/stream?key=" + key, filename);
        var editorConfig = new OnlyOfficeConfigResponse.EditorConfig(
            mode, callbackHost + "/api/v1/onlyoffice/callback?key=" + key);
        String documentType = documentType(ext);

        // 문서 서버는 토큰 안의 값으로 설정을 검증한다 → 사용자가 mode를 edit으로 바꿔도 무효
        Map<String, Object> signed = new LinkedHashMap<>();
        signed.put("documentType", documentType);
        signed.put("document", document);
        signed.put("editorConfig", editorConfig);
        String token = jwt.sign(signed).orElse(null);

        return new OnlyOfficeConfigResponse(documentType, document, editorConfig, token);
    }

    // -------------------------------------------------------------------------
    // 문서 서버: 다운로드
    // -------------------------------------------------------------------------

    /** 문서 서버의 파일 다운로드. Authorization JWT가 유효해야 한다. */
    public Path pathForDocumentServer(String key, String authorizationHeader) {
        NasFileRegistry.Entry entry = requireEntry(key);
        Map<String, Object> claims = jwt.verify(OnlyOfficeJwt.bearer(authorizationHeader))
            .orElseThrow(() -> new AccessDeniedException("문서 서버 토큰이 유효하지 않습니다."));
        // 토큰에 URL이 들어 있으면 같은 파일 키인지 확인한다
        if (claims.get("url") instanceof String url && !url.contains("key=" + key)) {
            throw new AccessDeniedException("토큰의 문서와 요청한 문서가 다릅니다.");
        }
        nasService.validatePath(entry.path().toString());
        return entry.path();
    }

    // -------------------------------------------------------------------------
    // 문서 서버: 저장 콜백
    // -------------------------------------------------------------------------

    /**
     * 저장 콜백 처리. 서명 검증에 실패하거나 값이 맞지 않으면 false (응답 {"error": 1}).
     * 본문의 서명되지 않은 값은 쓰지 않는다.
     */
    public boolean handleCallback(String key, Map<String, Object> body, String authorizationHeader) {
        String token = body != null && body.get("token") instanceof String t
            ? t : OnlyOfficeJwt.bearer(authorizationHeader);
        var claimsOpt = jwt.verify(token);
        if (claimsOpt.isEmpty()) {
            log.warn("OnlyOffice 콜백 거부: 서명 없음 또는 위조 (key={})", key);
            return false;
        }
        Map<String, Object> claims = claimsOpt.get();
        if (!key.equals(claims.get("key"))) {
            log.warn("OnlyOffice 콜백 거부: 키 불일치 (query={}, token={})", key, claims.get("key"));
            return false;
        }
        if (!(claims.get("status") instanceof Number status) || status.intValue() != 2) {
            return true;    // 저장 완료(2)가 아닌 상태 알림은 처리할 일이 없다
        }
        if (!(claims.get("url") instanceof String url)) {
            return false;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (uri.getHost() == null || !props.effectiveDownloadHosts().contains(uri.getHost())) {
            log.warn("OnlyOffice 콜백 거부: 허용되지 않은 다운로드 호스트 {}", uri.getHost());
            return false;
        }
        NasFileRegistry.Entry entry = registry.resolve(key);
        if (entry == null) {
            return false;
        }
        nasService.validatePath(entry.path().toString());

        byte[] bytes = downloader.download(uri);
        if (bytes == null) {
            return false;
        }
        try {
            Files.write(entry.path(), bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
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
