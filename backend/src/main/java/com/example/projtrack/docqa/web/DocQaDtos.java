package com.example.projtrack.docqa.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

/** 증적 챗봇 API 요청·응답 (slice-evidence-qa.md §F, docs/api.md "증적 챗봇") */
public final class DocQaDtos {

    private DocQaDtos() {}

    /** 질문 1~300자. 저장하지 않고 로그에도 남기지 않는다 (Q-6) */
    public record AskRequest(@NotBlank @Size(max = 300) String question) {}

    /** 버튼이 다시 보낼 행동. Q-a2는 본문 검색({@code FILE_SEARCH})만 만든다 */
    public record Action(String intent, String q, String targetType, Long targetId, Long evidenceTypeId) {}

    /** 목록형 답 (Q-b 규칙 응답). Q-a2는 늘 빈 목록 */
    public record AskItem(String kind, String label, String fileKey, String path, String sub) {}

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
                                 OffsetDateTime lastIndexedAt, String reasonDisabled, boolean canReindex) {}

    public record FileResponse(long fileId, String fileName, String path, String status, String skipReason,
                               String error, long sizeBytes, OffsetDateTime modifiedAt) {}

    public record AmountSensitiveRequest(@NotNull Boolean amountSensitive, @Size(max = 1000) String reason) {}

    public record AdminProject(long projectId, int indexed, int pending, int failed, int skipped, long chunks) {}

    /** 관리자 현황: 사업 ID별 건수만 (파일명·본문·질문 없음) */
    public record AdminStatus(boolean enabled, int queueLength, int failedTotal, List<AdminProject> projects) {}
}
