package com.example.projtrack.nas.dto;

public record ProjectFolderResponse(
    Long folderId,
    Long projectId,
    String label,
    String nasPath,
    String description,
    int sortOrder,
    /** 예산 자료 폴더 (증적 챗봇 금액 민감) */
    boolean amountSensitive
) {}
