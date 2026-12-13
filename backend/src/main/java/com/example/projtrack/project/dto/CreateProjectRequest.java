package com.example.projtrack.project.dto;

import jakarta.validation.constraints.NotBlank;

import java.time.LocalDate;

/**
 * 신규 사업 등록 요청 DTO.
 * type: INTERNAL | GOV
 * evidenceFolderPath를 보내면 evidenceFolderLabel 이름으로 NAS 폴더를 함께 등록한다 (선택).
 * templateId를 보내면 그 템플릿으로 공정·마일스톤·(정부사업) 협약 기간·의무 일정·비목을 함께 만든다.
 * 이때 startDate(= 협약 시작일)는 필수, endDate가 없으면 템플릿 기본 기간으로 정한다 (slice-admin.md §E).
 */
public record CreateProjectRequest(
    @NotBlank String name,
    @NotBlank String type,
    String phase,
    LocalDate startDate,
    LocalDate endDate,
    String summary,
    String evidenceFolderLabel,
    String evidenceFolderPath,
    Long templateId
) {
    public CreateProjectRequest(String name, String type, String phase, LocalDate startDate, LocalDate endDate,
                                String summary, String evidenceFolderLabel, String evidenceFolderPath) {
        this(name, type, phase, startDate, endDate, summary, evidenceFolderLabel, evidenceFolderPath, null);
    }
}
