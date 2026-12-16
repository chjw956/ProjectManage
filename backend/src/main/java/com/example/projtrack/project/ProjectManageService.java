package com.example.projtrack.project;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.auth.repository.DeptRepository;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.dto.UpdateProjectRequest;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

/**
 * 사업 정보 관리: 정보 수정, 보관(종료)·보관 해제 (slice-admin.md §B, 결정 A-2·A-6, 설계 D-2).
 *
 * <ul>
 *   <li>수정·보관: 관리 권한(활성 PM, PMO(기밀 제외)). 보관 사업은 고칠 수 없다</li>
 *   <li>보관 해제: PMO만 (기밀 포함)</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ProjectManageService {

    static final Set<String> SECURITY_LEVELS = Set.of("NORMAL", "CONFIDENTIAL", "SECRET");
    private static final Map<String, String> LEVEL_LABEL = Map.of(
        "NORMAL", "일반", "CONFIDENTIAL", "대외비", "SECRET", "기밀");

    private final ProjectRepository projectRepo;
    private final DeptRepository deptRepo;
    private final ProjectAccessChecker accessChecker;
    private final HistoryRecorder history;
    private final AuditRecorder audit;
    private final Clock clock;
    private final org.springframework.context.ApplicationEventPublisher events;

    public void update(Long projectId, UpdateProjectRequest req) {
        accessChecker.checkManage(projectId);
        UserContext me = accessChecker.requireActiveUser();
        Project p = load(projectId);

        // ---- 새 값 계산 (null = 유지)
        String name = req.name() == null ? p.getName() : req.name().strip();
        if (name.isEmpty()) throw new IllegalArgumentException("사업명을 입력하세요.");
        String phase = req.phase() == null ? p.getPhase() : blankToNull(req.phase());
        String summary = req.summary() == null ? p.getSummary() : blankToNull(req.summary());
        LocalDate start = Boolean.TRUE.equals(req.clearStartDate()) ? null
            : req.startDate() != null ? req.startDate() : p.getStartDate();
        LocalDate end = Boolean.TRUE.equals(req.clearEndDate()) ? null
            : req.endDate() != null ? req.endDate() : p.getEndDate();
        if (start != null && end != null && end.isBefore(start)) {
            throw new IllegalArgumentException("종료일은 시작일 이후여야 합니다.");
        }
        String level = req.securityLevel() == null ? p.getSecurityLevel() : req.securityLevel();
        if (!SECURITY_LEVELS.contains(level)) throw new IllegalArgumentException("알 수 없는 보안등급: " + level);
        String dept = req.ownerDeptCode() == null ? p.getOwnerDeptCode() : blankToNull(req.ownerDeptCode());
        if (dept != null && !Objects.equals(dept, p.getOwnerDeptCode()) && !deptRepo.existsById(dept)) {
            throw new IllegalArgumentException("없는 부서 코드입니다: " + dept);
        }

        boolean periodChanged = !Objects.equals(start, p.getStartDate()) || !Objects.equals(end, p.getEndDate());
        boolean levelChanged = !Objects.equals(level, p.getSecurityLevel());
        boolean deptChanged = !Objects.equals(dept, p.getOwnerDeptCode());
        boolean phaseChanged = !Objects.equals(phase, p.getPhase());
        String reason = blankToNull(req.reason());
        if ((periodChanged || levelChanged || deptChanged) && reason == null) {
            throw new IllegalArgumentException("사업 기간·보안등급·주관 부서를 바꾸려면 사유를 입력하세요.");
        }

        // ---- 이력 (적용 전 값으로)
        if (periodChanged) {
            history.record(projectId, "SCHEDULE_CHANGED",
                "사업 기간: " + period(p.getStartDate(), p.getEndDate()) + " → " + period(start, end),
                Map.of("startDate", str(p.getStartDate()), "endDate", str(p.getEndDate())),
                Map.of("startDate", str(start), "endDate", str(end)), reason, "PROJECT", projectId);
        }
        if (levelChanged || deptChanged) {
            List<String> parts = new ArrayList<>();
            Map<String, Object> before = new LinkedHashMap<>();
            Map<String, Object> after = new LinkedHashMap<>();
            if (levelChanged) {
                parts.add("보안등급 " + LEVEL_LABEL.get(p.getSecurityLevel()) + " → " + LEVEL_LABEL.get(level));
                before.put("securityLevel", p.getSecurityLevel());
                after.put("securityLevel", level);
            }
            if (deptChanged) {
                parts.add("주관 부서 " + deptName(p.getOwnerDeptCode()) + " → " + deptName(dept));
                before.put("ownerDeptCode", str(p.getOwnerDeptCode()));
                after.put("ownerDeptCode", str(dept));
            }
            history.record(projectId, "PROJECT_UPDATED", "사업 정보 변경: " + String.join(", ", parts),
                before, after, reason, "PROJECT", projectId);
        }
        if (levelChanged) {
            // 보안등급은 조회 범위를 바꾸므로 감사 로그에도 남긴다
            audit.event(me.userId(), me.username(), "SECURITY_CHANGED", projectId,
                Map.of("before", p.getSecurityLevel(), "after", level, "reason", reason));
            // 기밀 전환이면 증적 본문 색인을 같은 트랜잭션에서 지운다 (slice-evidence-qa.md Q-4)
            events.publishEvent(new ProjectSecurityChangedEvent(projectId, p.getSecurityLevel(), level));
        }
        if (phaseChanged) {
            history.record(projectId, "PHASE_CHANGED",
                "단계: " + Objects.requireNonNullElse(p.getPhase(), "미정") + " → " + Objects.requireNonNullElse(phase, "미정"),
                Map.of("phase", str(p.getPhase())), Map.of("phase", str(phase)), reason, "PROJECT", projectId);
        }

        p.setName(name);
        p.setPhase(phase);
        p.setSummary(summary);
        p.setStartDate(start);
        p.setEndDate(end);
        p.setSecurityLevel(level);
        p.setOwnerDeptCode(dept);
        projectRepo.save(p);
    }

    public void archive(Long projectId, String reason) {
        UserContext me = accessChecker.checkArchive(projectId);
        String r = requireReason(reason, "보관");
        Project p = load(projectId);
        p.setArchivedAt(OffsetDateTime.now(clock));
        p.setArchivedBy(me.userId());
        p.setArchivedReason(r);
        projectRepo.save(p);
        history.record(projectId, "PROJECT_ARCHIVED", "사업 보관(종료)", null, Map.of("archived", true), r,
            "PROJECT", projectId, HistoryRecorder.IMPORTANCE_MAJOR);
    }

    public void unarchive(Long projectId, String reason) {
        accessChecker.checkUnarchive(projectId);
        String r = requireReason(reason, "보관 해제");
        Project p = load(projectId);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("archivedAt", String.valueOf(p.getArchivedAt()));
        before.put("archivedReason", str(p.getArchivedReason()));
        p.setArchivedAt(null);
        p.setArchivedBy(null);
        p.setArchivedReason(null);
        projectRepo.save(p);
        history.record(projectId, "PROJECT_UNARCHIVED", "사업 보관 해제", before, Map.of("archived", false), r,
            "PROJECT", projectId, HistoryRecorder.IMPORTANCE_MAJOR);
    }

    // -------------------------------------------------------------------------

    private Project load(Long projectId) {
        return projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
    }

    private String deptName(String code) {
        if (code == null) return "미지정";
        return deptRepo.findById(code).map(d -> d.getDeptName()).orElse(code);
    }

    private static String requireReason(String reason, String what) {
        String r = blankToNull(reason);
        if (r == null) throw new IllegalArgumentException(what + " 사유를 입력하세요.");
        return r;
    }

    private static String period(LocalDate s, LocalDate e) {
        return (s == null ? "미정" : s.toString()) + "~" + (e == null ? "미정" : e.toString());
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
