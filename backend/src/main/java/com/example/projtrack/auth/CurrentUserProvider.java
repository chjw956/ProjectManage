package com.example.projtrack.auth;

import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.domain.AppUserRole;
import com.example.projtrack.auth.policy.UserContext;
import com.example.projtrack.auth.domain.AppUserAffiliation;
import com.example.projtrack.auth.repository.AppUserAffiliationRepository;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.auth.repository.AppUserRoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 현재 요청 사용자 → 권한 판정용 {@link UserContext}.
 *
 * <p><b>동기화된 로컬 app_user만 읽는다.</b> 요청 처리 중 e-HR을 호출하지 않으므로
 * e-HR 장애와 무관하게 마지막 동기화 값으로 판정한다.</p>
 */
@Component
@RequiredArgsConstructor
public class CurrentUserProvider {

    private final AppUserRepository userRepo;
    private final AppUserRoleRepository roleRepo;
    private final AppUserAffiliationRepository affiliationRepo;

    /** 인증된 사용자명. 인증이 없거나 익명이면 empty. */
    public Optional<String> currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return Optional.ofNullable(auth.getName());
    }

    /** 현재 사용자. app_user에 없는 계정이면 empty (→ 모든 사업 NONE). */
    public Optional<UserContext> current() {
        return currentUsername().flatMap(userRepo::findByUsername).map(this::toContext);
    }

    public Optional<AppUser> currentAppUser() {
        return currentUsername().flatMap(userRepo::findByUsername);
    }

    public UserContext toContext(AppUser u) {
        var roles = roleRepo.findByUserId(u.getUserId()).stream()
            .map(AppUserRole::getRole)
            .collect(Collectors.toSet());
        return new UserContext(u.getUserId(), u.getUsername(), u.getEmploymentStatus(),
            u.getDeptCode(), u.isDeptHead(), roles, headOfDeptCodes(u));
    }

    /** 소속이 있으면 재직 중인 소속의 팀장 부서 전체, 없으면 app_user 값 (V21) */
    private Set<String> headOfDeptCodes(AppUser u) {
        List<AppUserAffiliation> affs = affiliationRepo.findByUserIdOrderByEmpNo(u.getUserId());
        if (affs.isEmpty()) {
            return u.isDeptHead() && u.getDeptCode() != null ? Set.of(u.getDeptCode()) : Set.of();
        }
        return affs.stream()
            .filter(a -> a.isDeptHead() && "ACTIVE".equals(a.getEmploymentStatus()) && a.getDeptCode() != null)
            .map(AppUserAffiliation::getDeptCode)
            .collect(Collectors.toSet());
    }
}
