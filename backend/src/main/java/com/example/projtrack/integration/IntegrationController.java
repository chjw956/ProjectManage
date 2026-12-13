package com.example.projtrack.integration;

import com.example.projtrack.briefing.dto.BriefingDtos;
import com.example.projtrack.gov.dto.ObligationDtos;
import com.example.projtrack.history.dto.DecisionDtos;
import com.example.projtrack.history.dto.IssueResponse;
import com.example.projtrack.history.dto.TimelineDtos;
import com.example.projtrack.integration.dto.IntegrationDtos;
import com.example.projtrack.weekly.dto.WeeklyDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 연동 API (slice-integration.md §B·§D). 인증은 {@link IntegrationAuthFilter}
 * (서비스 토큰 + {@code X-Integration-User}), 응답은 요청 사용자 권한 범위.
 */
@Tag(name = "Integration")
@RestController
@RequestMapping("/api/integration/v1")
@RequiredArgsConstructor
public class IntegrationController {

    private final IntegrationService service;

    @Operation(summary = "[연동] 사업 목록·상태 (기밀 제외)")
    @GetMapping("/projects")
    public List<IntegrationDtos.ProjectRow> integrationProjects(@RequestParam(required = false) String q,
                                                     @RequestParam(required = false) String type,
                                                     @RequestParam(required = false) String status) {
        return service.projects(q, type, status);
    }

    @Operation(summary = "[연동] 사업 홈 요약 + 참여자")
    @GetMapping("/projects/{projectId}")
    public IntegrationDtos.ProjectDetail integrationProject(@PathVariable Long projectId) {
        return service.project(projectId);
    }

    @Operation(summary = "[연동] 타임라인 (금액 없음)")
    @GetMapping("/projects/{projectId}/timeline")
    public IntegrationDtos.Linked<TimelineDtos.Page> integrationTimeline(
            @PathVariable Long projectId,
            @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) List<String> types, @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "false") boolean major,
            @RequestParam(defaultValue = "0") int page, @RequestParam(required = false) Integer size) {
        return service.timeline(projectId, from, to, types, q, major, page, size);
    }

    @Operation(summary = "[연동] 결정 로그")
    @GetMapping("/projects/{projectId}/decisions")
    public IntegrationDtos.Linked<List<DecisionDtos.Response>> integrationDecisions(
            @PathVariable Long projectId, @RequestParam(defaultValue = "false") boolean validOnly) {
        return service.decisions(projectId, validOnly);
    }

    @Operation(summary = "[연동] 이슈")
    @GetMapping("/projects/{projectId}/issues")
    public IntegrationDtos.Linked<List<IssueResponse>> integrationIssues(@PathVariable Long projectId,
                                                             @RequestParam(defaultValue = "open") String status) {
        return service.issues(projectId, status);
    }

    @Operation(summary = "[연동] 의무 일정 (정부사업)")
    @GetMapping("/projects/{projectId}/obligations")
    public IntegrationDtos.Linked<List<ObligationDtos.Item>> integrationObligations(@PathVariable Long projectId) {
        return service.obligations(projectId);
    }

    @Operation(summary = "[연동] 예산 집행률·지연 건수 (금액 없음)")
    @GetMapping("/projects/{projectId}/budget-rate")
    public IntegrationDtos.BudgetRate integrationBudgetRate(@PathVariable Long projectId) {
        return service.budgetRate(projectId);
    }

    @Operation(summary = "[연동] 온보딩 브리핑 (지금 자동본)")
    @GetMapping("/projects/{projectId}/briefing")
    public IntegrationDtos.Linked<BriefingDtos.Briefing> integrationBriefing(@PathVariable Long projectId) {
        return service.briefing(projectId);
    }

    @Operation(summary = "[연동] 회의록 이벤트 등록 (외부 ID로 재전송 안전)")
    @PostMapping("/projects/{projectId}/events/meeting")
    public ResponseEntity<IntegrationDtos.Recorded> integrationMeeting(@PathVariable Long projectId,
                                                           @RequestBody IntegrationDtos.MeetingRequest req) {
        var r = service.meeting(projectId, req);
        return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK).body(r);
    }

    @Operation(summary = "[연동] 그룹웨어 결재 완료 등록 (외부 ID로 재전송 안전)")
    @PostMapping("/projects/{projectId}/events/approval")
    public ResponseEntity<IntegrationDtos.Recorded> integrationApproval(@PathVariable Long projectId,
                                                            @RequestBody IntegrationDtos.ApprovalRequest req) {
        var r = service.approval(projectId, req);
        return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK).body(r);
    }

    @Operation(summary = "[연동] 주간 업데이트 등록 (일반 API와 같은 규칙)")
    @PutMapping("/projects/{projectId}/weekly")
    public WeeklyDtos.Update integrationWeekly(@PathVariable Long projectId, @RequestBody WeeklyDtos.Submit req) {
        return service.weekly(projectId, req);
    }
}
