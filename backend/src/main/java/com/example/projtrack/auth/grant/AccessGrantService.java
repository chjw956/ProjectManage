package com.example.projtrack.auth.grant;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.policy.ProjectScope;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.notify.NotificationService;
import com.example.projtrack.project.domain.ProjectMember;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * 기밀 사업 열람 권한 (결정 D-3): PMO 요청 → 사업 활성 PM 승인 → 최대 30일, 조회만.
 * 요청·승인·거절·회수는 모두 감사 로그에 남긴다.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class AccessGrantService {

    private final ProjectAccessChecker accessChecker;
    private final ProjectAccessGrantRepository grantRepo;
    private final ProjectRepository projectRepo;
    private final ProjectMemberRepository memberRepo;
    private final AppUserRepository userRepo;
    private final NotificationService notificationService;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    /** PMO가 이름·상태만 보이는 기밀 사업의 열람을 요청한다. */
    public AccessGrantResponse request(Long projectId, String reason, int days) {
        UserContext pmo = accessChecker.requirePmo();
        var project = projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
        if (!"SECRET".equals(project.getSecurityLevel())) {
            throw new IllegalArgumentException("기밀 사업만 열람 요청을 할 수 있습니다.");
        }
        if (accessChecker.decisionOf(projectId).scope() != ProjectScope.MASKED) {
            throw new IllegalArgumentException("이미 조회할 수 있는 사업입니다.");
        }
        if (grantRepo.existsByProjectIdAndGranteeUserIdAndStatus(projectId, pmo.userId(), "REQUESTED")) {
            throw new IllegalArgumentException("처리 대기 중인 요청이 있습니다.");
        }
        if (days < 1 || days > 30) {
            throw new IllegalArgumentException("열람 기간은 1~30일이어야 합니다.");
        }

        ProjectAccessGrant g = new ProjectAccessGrant();
        g.setProjectId(projectId);
        g.setGranteeUserId(pmo.userId());
        g.setRequestedReason(reason.strip());
        g.setRequestedDays(days);
        g.setStatus("REQUESTED");
        grantRepo.save(g);

        String requester = displayName(pmo.userId());
        notificationService.send(activePmIds(projectId), projectId, "ACCESS_REQUESTED",
            "'" + project.getName() + "' 기밀 사업 열람 요청: " + requester + " (" + days + "일). 사유: " + g.getRequestedReason());
        auditRecorder.event(pmo.userId(), pmo.username(), "ACCESS_REQUESTED", projectId,
            Map.of("grantId", g.getGrantId(), "days", days, "reason", g.getRequestedReason()));
        return toResponse(g);
    }

    /** 사업 활성 PM이 승인·거절한다. 승인하면 승인 시점부터 요청 일수만큼 유효. */
    public AccessGrantResponse decide(Long projectId, Long grantId, boolean approve, String comment) {
        UserContext pm = accessChecker.checkActivePm(projectId);
        ProjectAccessGrant g = find(projectId, grantId);
        if (!"REQUESTED".equals(g.getStatus())) {
            throw new IllegalArgumentException("이미 처리된 요청입니다.");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        g.setStatus(approve ? "APPROVED" : "REJECTED");
        g.setDecidedBy(pm.userId());
        g.setDecidedAt(now);
        g.setDecisionComment(comment);
        if (approve) {
            g.setExpiresAt(now.plusDays(g.getRequestedDays()));
        }

        var project = projectRepo.getReferenceById(projectId);
        notificationService.send(List.of(g.getGranteeUserId()), projectId, "ACCESS_DECIDED",
            "'" + project.getName() + "' 기밀 사업 열람 요청이 " + (approve
                ? "승인되었습니다. " + g.getExpiresAt().toLocalDate() + "까지 조회할 수 있습니다."
                : "거절되었습니다.") + (comment == null || comment.isBlank() ? "" : " (" + comment + ")"));
        auditRecorder.event(pm.userId(), pm.username(), approve ? "ACCESS_APPROVED" : "ACCESS_REJECTED", projectId,
            Map.of("grantId", grantId, "granteeUserId", g.getGranteeUserId()));
        return toResponse(g);
    }

    /** 사업 활성 PM이 유효한 권한을 즉시 회수한다 (사유 필수). */
    public AccessGrantResponse revoke(Long projectId, Long grantId, String reason) {
        UserContext pm = accessChecker.checkActivePm(projectId);
        ProjectAccessGrant g = find(projectId, grantId);
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (!g.activeAt(now)) {
            throw new IllegalArgumentException("유효한 열람 권한이 아닙니다.");
        }
        g.setStatus("REVOKED");
        g.setRevokedReason(reason.strip());
        g.setExpiresAt(now);

        var project = projectRepo.getReferenceById(projectId);
        notificationService.send(List.of(g.getGranteeUserId()), projectId, "ACCESS_DECIDED",
            "'" + project.getName() + "' 기밀 사업 열람 권한이 회수되었습니다. 사유: " + g.getRevokedReason());
        auditRecorder.event(pm.userId(), pm.username(), "ACCESS_REVOKED", projectId,
            Map.of("grantId", grantId, "granteeUserId", g.getGranteeUserId(), "reason", g.getRevokedReason()));
        return toResponse(g);
    }

    /** 사업 PM은 전체 내역, PMO는 자기 요청만 본다. */
    @Transactional(readOnly = true)
    public List<AccessGrantResponse> list(Long projectId) {
        UserContext user = accessChecker.requireActiveUser();
        boolean pm;
        try {
            accessChecker.checkActivePm(projectId);
            pm = true;
        } catch (AccessDeniedException e) {
            pm = false;
        }
        List<ProjectAccessGrant> grants;
        if (pm) {
            grants = grantRepo.findByProjectIdOrderByCreatedAtDesc(projectId);
        } else if (user.hasRole("PMO")) {
            grants = grantRepo.findByProjectIdAndGranteeUserIdOrderByCreatedAtDesc(projectId, user.userId());
        } else {
            throw new AccessDeniedException("열람 권한 내역을 볼 수 없습니다.");
        }
        return grants.stream().map(this::toResponse).toList();
    }

    /** PMO 본인이 보낸 열람 요청 전체 (관리자 콘솔 "기밀 열람 요청" 탭, slice-admin.md §A). 사업명은 PMO가 목록에서도 보는 값 */
    @Transactional(readOnly = true)
    public List<MyAccessGrant> mine() {
        UserContext user = accessChecker.requirePmo();
        var grants = grantRepo.findByGranteeUserIdOrderByCreatedAtDesc(user.userId());
        Map<Long, String> names = new java.util.HashMap<>();
        projectRepo.findAllById(grants.stream().map(ProjectAccessGrant::getProjectId).distinct().toList())
            .forEach(p -> names.put(p.getProjectId(), p.getName()));
        return grants.stream().map(g -> new MyAccessGrant(names.get(g.getProjectId()), toResponse(g))).toList();
    }

    public record MyAccessGrant(String projectName, AccessGrantResponse grant) {}

    // -------------------------------------------------------------------------

    private ProjectAccessGrant find(Long projectId, Long grantId) {
        return grantRepo.findById(grantId)
            .filter(g -> g.getProjectId().equals(projectId))
            .orElseThrow(() -> new NoSuchElementException("Access grant not found: " + grantId));
    }

    private List<Long> activePmIds(Long projectId) {
        return memberRepo.findActiveByProjectAndRole(projectId, "PM", LocalDate.now(clock)).stream()
            .map(ProjectMember::getUserId).toList();
    }

    private String displayName(Long userId) {
        return userId == null ? null : userRepo.findById(userId).map(AppUser::getDisplayName).orElse(null);
    }

    private AccessGrantResponse toResponse(ProjectAccessGrant g) {
        return new AccessGrantResponse(g.getGrantId(), g.getProjectId(), g.getGranteeUserId(),
            displayName(g.getGranteeUserId()), g.getRequestedReason(), g.getRequestedDays(), g.getStatus(),
            displayName(g.getDecidedBy()), g.getDecidedAt(), g.getDecisionComment(), g.getExpiresAt(),
            g.getRevokedReason(), g.getCreatedAt(), g.activeAt(OffsetDateTime.now(clock)));
    }
}
