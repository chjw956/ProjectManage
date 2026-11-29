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
    public record Document(
        String fileType,
        String key,
        String url,
        String title
    ) {}

    public record EditorConfig(
        String mode,
        String callbackUrl
    ) {}
}
