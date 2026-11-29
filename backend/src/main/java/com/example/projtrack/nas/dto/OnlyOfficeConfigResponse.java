package com.example.projtrack.nas.dto;

/**
 * OnlyOffice DocEditor 설정.
 * token: documentType·document·editorConfig를 서명한 JWT. 프론트는 설정과 함께 그대로 넘긴다.
 * 서버에 비밀키가 없으면 null.
 */
public record OnlyOfficeConfigResponse(
    String documentType,
    Document document,
    EditorConfig editorConfig,
    String token
) {
    /**
     * @param key 편집 세션 키 (DocumentSessions). 파일 키(fileKey)와 다르다
     * @param url 문서 서버가 파일을 받는 주소 (fileKey 사용)
     */
    public record Document(
        String fileType,
        String key,
        String url,
        String title
    ) {}

    /**
     * @param lang   편집기 언어 (ko)
     * @param region 날짜·숫자 형식 (ko-KR)
     */
    public record EditorConfig(
        String mode,
        String callbackUrl,
        String lang,
        String region,
        User user,
        Customization customization
    ) {}

    /** 편집기에 표시되는 사용자 (공동 편집 시 이름 표시) */
    public record User(String id, String name) {}

    /** forcesave: 저장 버튼(Ctrl+S)을 누르면 즉시 저장 콜백(status 6)을 보낸다 */
    public record Customization(boolean forcesave) {}
}
