package com.example.projtrack.auth;

import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.domain.AppUserRole;
import com.example.projtrack.auth.dto.AdminUserResponse;
import com.example.projtrack.auth.policy.AccessPolicy;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.auth.repository.AppUserRoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 사용자·전역 역할 관리 (SYS_ADMIN 전용, 화면은 5단계 관리자 콘솔).
 * 역할 변경은 사유 필수, 감사 로그 ROLE_CHANGED.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class AdminUserService {

    static final Set<String> ROLES = Set.of(AccessPolicy.SYS_ADMIN, AccessPolicy.PMO, AccessPolicy.FINANCE);

    private final ProjectAccessChecker accessChecker;
    private final AppUserRepository userRepo;
    private final AppUserRoleRepository roleRepo;
    private final CurrentUserProvider currentUser;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public List<AdminUserResponse> search(String q) {
        accessChecker.checkAdmin();
        return userRepo.search(normalize(q)).stream().limit(200).map(this::toResponse).toList();
    }

    public AdminUserResponse setRoles(Long userId, List<String> roles, String reason) {
        UserContext admin = accessChecker.checkAdmin();
        AppUser target = userRepo.findById(userId)
            .orElseThrow(() -> new NoSuchElementException("User not found: " + userId));
        Set<String> next = new TreeSet<>(roles);
        if (!ROLES.containsAll(next)) {
            throw new IllegalArgumentException("알 수 없는 역할입니다: " + next + " (허용: " + new TreeSet<>(ROLES) + ")");
        }
        if (admin.userId().equals(userId) && !next.contains(AccessPolicy.SYS_ADMIN)) {
            throw new IllegalArgumentException("자기 자신의 시스템 관리자 역할은 해제할 수 없습니다.");
        }
        Set<String> before = new TreeSet<>(currentUser.toContext(target).globalRoles());
        if (before.equals(next)) {
            return toResponse(target);
        }
        for (AppUserRole r : roleRepo.findByUserId(userId)) {
            if (!next.contains(r.getRole())) roleRepo.delete(r);
        }
        for (String role : next) {
            if (!before.contains(role)) roleRepo.save(new AppUserRole(userId, role));
        }
        roleRepo.flush();
        auditRecorder.event(admin.userId(), admin.username(), "ROLE_CHANGED", null,
            Map.of("userId", userId, "username", target.getUsername(),
                "before", List.copyOf(before), "after", List.copyOf(next), "reason", reason.strip()));
        return toResponse(target);
    }

    private AdminUserResponse toResponse(AppUser u) {
        var roles = currentUser.toContext(u).globalRoles().stream().sorted().toList();
        return new AdminUserResponse(u.getUserId(), u.getUsername(), u.getDisplayName(), u.getDept(),
            u.getEmploymentStatus(), roles);
    }

    static String normalize(String q) {
        return q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
    }
}
