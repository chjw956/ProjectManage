package com.example.projtrack.auth.grant;

import com.example.projtrack.auth.audit.AuditRecorder;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 기밀 열람 권한 만료 기록 (docs/plans/logging-review.md L-G).
 * 권한은 만료 시각이 지나면 판정에서 저절로 빠진다. 이 배치는 "언제 끝났는지"를 감사 로그 ACCESS_EXPIRED로 한 번 남긴다.
 * 행위자는 system(사용자 ID 없음), 받은 사람은 detail에 둔다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccessGrantExpiryService {

    static final String SYSTEM = "system";

    private final ProjectAccessGrantRepository grantRepo;
    private final AppUserRepository userRepo;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    /** @return 이번에 기록한 건수 */
    @Transactional
    public int recordExpired() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        var expired = grantRepo.findExpiredUnaudited(now);
        for (ProjectAccessGrant g : expired) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("grantId", g.getGrantId());
            detail.put("granteeUserId", g.getGranteeUserId());
            detail.put("granteeUsername", userRepo.findById(g.getGranteeUserId()).map(AppUser::getUsername).orElse(null));
            detail.put("expiresAt", g.getExpiresAt().toString());
            auditRecorder.event(null, SYSTEM, "ACCESS_EXPIRED", g.getProjectId(), detail);
            g.setExpiryAuditedAt(now);
        }
        if (!expired.isEmpty()) {
            log.info("기밀 열람 권한 만료 기록 {}건", expired.size());
        }
        return expired.size();
    }
}
