package com.example.projtrack.docqa.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** 증적 챗봇 API 요청·응답 (slice-evidence-qa.md §F, docs/api.md "증적 챗봇") */
public final class DocQaDtos {

    private DocQaDtos() {}

    /**
     * 질문 1~300자. 저장하지 않고 로그에도 남기지 않는다 (Q-6).
     * {@code action}: 되묻기·이어 묻기 버튼을 누르면 버튼의 행동을 그대로 보낸다 (질문 해석을 건너뛴다)
     */
    public record AskRequest(@NotBlank @Size(max = 300) String question, @Valid Action action) {
        public AskRequest(String question) {
            this(question, null);
        }
    }

    /**
     * 버튼이 다시 보낼 행동.
     * {@code intent}가 null이면 {@code q}를 새 질문으로 보낸다(추천 질문). {@code FILE_SEARCH}면 {@code q}로 본문 검색.
     * {@code targetType}: {@code PAYMENT}·{@code OBLIGATION}·{@code BUDGET_LINE}
     */
    public record Action(@Size(max = 40) String intent, @Size(max = 300) String q, @Size(max = 20) String targetType,
                         Long targetId, Long evidenceTypeId) {}

    /**
     * 목록형 답 한 줄 (규칙 응답).
     *
     * @param kind    {@code EVIDENCE}·{@code OBLIGATION}·{@code PAYMENT}·{@code BUDGET_LINE}·{@code FILE}
     * @param refId   그 대상의 ID (증빙 항목·의무 일정·집행 항목·비목, 파일은 문서 링크 ID). 화면 링크용
     * @param status  상태 코드 (배지용, 없으면 null)
     * @param fileKey NAS 파일 열기 키 ({@code FILE}만), {@code url}은 URL 링크 ({@code FILE}만)
     */
    public record AskItem(String kind, Long refId, String label, String sub, String status, String fileKey, String path,
                          String url) {}

    public record Choice(String label, Action action) {}

    public record MatchRange(int start, int length) {}

    /**
     * 본문 검색 결과 문단.
     * {@code fileKey}로 기존 파일 열기(`/api/files/stream`, 권한 재검사)를 쓴다. {@code matches}는 {@code text} 안의 강조 위치
     */
    public record Passage(String fileName, String path, String fileKey, String locator, String text,
                          List<MatchRange> matches) {}

    public record AskResponse(String intent, String message, List<AskItem> items, List<Passage> passages,
                              List<Choice> choices, List<Choice> followUps, int excludedSensitive) {}

    /**
     * @param reasonDisabled {@code OFF}(색인이 꺼짐) · {@code NO_FOLDER}(등록 폴더 없음) · null
     * @param canReindex     다시 색인·실패 목록 버튼 (활성 PM, 보관 아님)
     */
    public record StatusResponse(boolean enabled, int indexed, int pending, int failed, int skipped,
                                 OffsetDateTime lastIndexedAt, String reasonDisabled, boolean canReindex,
                                 List<String> suggestions) {}

    public record FileResponse(long fileId, String fileName, String path, String status, String skipReason,
                               String error, long sizeBytes, OffsetDateTime modifiedAt) {}

    public record AmountSensitiveRequest(@NotNull Boolean amountSensitive, @Size(max = 1000) String reason) {}

    public record AdminProject(long projectId, int indexed, int pending, int failed, int skipped, long chunks) {}

    /**
     * 질문 통계 (U-3, 서버 메모리라 재시작하면 0부터). 질문 본문은 없다.
     *
     * @param byIntent     의도별 질문 수
     * @param unrecognized 규칙으로 해석하지 못해 본문 검색으로 넘긴 수 (버튼으로 고른 본문 검색은 빼고)
     */
    public record QuestionStats(OffsetDateTime since, long total, long unrecognized, Map<String, Long> byIntent) {}

    /** 관리자 현황: 사업 ID별 건수만 (파일명·본문·질문 없음) */
    public record AdminStatus(boolean enabled, int queueLength, int failedTotal, List<AdminProject> projects,
                              QuestionStats questions) {}
}
