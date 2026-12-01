package com.example.projtrack.nas.dto;

/** 신규 파일 생성 결과. path = NAS 전체 경로 */
public record CreatedFileResponse(String fileKey, String path) {}
