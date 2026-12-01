package com.example.projtrack.nas.dto;

/**
 * NAS 파일 정보.
 *
 * @param fileKey 파일 접근 키 (UUID, 서버 메모리 레지스트리)
 * @param path    NAS 전체 경로 (화면 표시·복사용)
 */
public record NasFileInfo(
    String name,
    String fileKey,
    long size,
    String lastModified,
    String extension,
    String path
) {}
