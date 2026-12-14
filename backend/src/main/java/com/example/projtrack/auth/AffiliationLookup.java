package com.example.projtrack.auth;

import com.example.projtrack.auth.domain.AppUserAffiliation;
import com.example.projtrack.auth.dto.AffiliationResponse;
import com.example.projtrack.auth.repository.AppUserAffiliationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 화면 표시용 소속 목록 (V21). 재직 중인 소속만, 본사 먼저. 모두 재직이 아니면 전체.
 * 소속이 없는 사용자(로컬 시드 등)는 빈 목록 → 화면은 deptName을 쓴다.
 */
@Component
@RequiredArgsConstructor
public class AffiliationLookup {

    private static final Comparator<AppUserAffiliation> ORDER = Comparator
        .comparing((AppUserAffiliation a) -> !"HQ".equals(a.getCompany()))
        .thenComparing(AppUserAffiliation::getEmpNo);

    private final AppUserAffiliationRepository repo;

    public List<AffiliationResponse> of(Long userId) {
        return userId == null ? List.of() : ofUsers(List.of(userId)).getOrDefault(userId, List.of());
    }

    public Map<Long, List<AffiliationResponse>> ofUsers(Collection<Long> userIds) {
        if (userIds.isEmpty()) return Map.of();
        return repo.findByUserIdIn(userIds).stream()
            .collect(Collectors.groupingBy(AppUserAffiliation::getUserId)).entrySet().stream()
            .collect(Collectors.toMap(Map.Entry::getKey, en -> toResponses(en.getValue())));
    }

    private static List<AffiliationResponse> toResponses(List<AppUserAffiliation> affs) {
        List<AppUserAffiliation> active = affs.stream().filter(a -> "ACTIVE".equals(a.getEmploymentStatus())).toList();
        return (active.isEmpty() ? affs : active).stream().sorted(ORDER)
            .map(a -> new AffiliationResponse(a.getCompany(), a.getDeptName(), a.getRankName()))
            .toList();
    }
}
