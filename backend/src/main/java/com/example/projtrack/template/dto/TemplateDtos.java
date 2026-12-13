package com.example.projtrack.template.dto;

import java.time.LocalDate;
import java.util.List;

/** 사업 템플릿 요청·응답 (slice-admin.md §E) */
public final class TemplateDtos {

    private TemplateDtos() {}

    /** 목록 행: 종류별 항목 수 */
    public record TemplateSummary(Long templateId, String name, String projectType, String description, int defaultMonths,
                          boolean active, int processCount, int taskCount, int milestoneCount, int obligationCount,
                          int budgetLineCount) {}

    /**
     * 항목. {@code key}는 요청 안에서 항목을 가리키는 값(응답은 항목 ID 문자열), TASK는 {@code parentKey}로 공정을 가리킨다.
     *
     * @param anchor      START(협약 시작일) / END(협약 종료일)
     * @param startOffset 기준점에서 일수 (공정·Task 시작, 마일스톤·의무 일정 날짜)
     * @param endOffset   공정·Task 종료 (없으면 시작과 같은 날)
     */
    public record TemplateItemSpec(String key, String kind, String parentKey, String name, String dept, String anchor,
                       Integer startOffset, Integer endOffset, String milestoneType, String obligationType,
                       List<Long> evidenceTypeIds) {}

    public record TemplateDetail(Long templateId, String name, String projectType, String description, int defaultMonths,
                         boolean active, List<TemplateItemSpec> items) {}

    /** 생성·수정: 항목은 이 목록으로 통째로 바꾼다 (순서 = 정렬) */
    public record TemplateRequest(String name, String projectType, String description, Integer defaultMonths,
                                  Boolean active, List<TemplateItemSpec> items) {}

    public record TemplatePreviewRow(String key, String kind, String parentKey, String name, LocalDate start, LocalDate end) {}

    /** 기준일을 넣어 본 실제 날짜 */
    public record TemplatePreview(LocalDate start, LocalDate end, List<TemplatePreviewRow> rows) {}

    public record TemplateFromProjectRequest(String name) {}
}
