package com.example.projtrack.auth;

import com.example.projtrack.auth.dto.MeResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MeService {

    private final CurrentUserProvider currentUser;
    private final AffiliationLookup affiliations;

    /** 등록된 사용자면 재직상태와 관계없이 반환한다 (퇴사자 화면 안내용). 미등록 계정은 403. */
    public MeResponse me() {
        var user = currentUser.currentAppUser()
            .orElseThrow(() -> new AccessDeniedException("등록되지 않은 사용자입니다."));
        var ctx = currentUser.toContext(user);
        return new MeResponse(user.getUserId(), user.getUsername(), user.getDisplayName(), user.getDept(),
            !ctx.headOfDeptCodes().isEmpty(), user.getEmploymentStatus(), ctx.globalRoles().stream().sorted().toList(),
            user.getEmail(), affiliations.of(user.getUserId()));
    }
}
