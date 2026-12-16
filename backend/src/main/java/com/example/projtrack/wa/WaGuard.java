package com.example.projtrack.wa;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/** WA 연동 공통 검사: 꺼짐·기밀·보관, 카드 소지자의 사번(본사·자회사 겸직 소속 포함, E-14), 활성 참여 여부. */
@Component
@RequiredArgsConstructor
public class WaGuard {

    private final WaProperties props;
    private final JdbcClient jdbc;
    private final Clock clock;

    public record ProjectState(boolean secret, boolean archived) {}

    public boolean enabled() {
        return props.enabled();
    }

    public void requireEnabled() {
        if (!props.enabled()) throw WaUnavailableException.off();
    }

    public ProjectState state(Long projectId) {
        return jdbc.sql("SELECT security_level = 'SECRET' AS secret, archived_at IS NOT NULL AS archived FROM project WHERE project_id = ?")
            .param(projectId)
            .query((rs, i) -> new ProjectState(rs.getBoolean("secret"), rs.getBoolean("archived")))
            .optional()
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));
    }

    /** 기밀 사업이면 403 SECRET (결정 C-9) */
    public ProjectState requireNotSecret(Long projectId) {
        ProjectState s = state(projectId);
        if (s.secret()) throw WaUnavailableException.secret();
        return s;
    }

    /** 보관된 사업은 읽기 전용 (결정 A-2) */
    public void requireNotArchived(ProjectState s) {
        if (s.archived()) {
            throw new org.springframework.security.access.AccessDeniedException("보관(종료)된 사업은 읽기 전용입니다.");
        }
    }

    public boolean isActiveParticipant(Long projectId, Long userId) {
        LocalDate today = LocalDate.now(clock);
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM project_member
                 WHERE project_id = ? AND user_id = ? AND joined_at <= ? AND (left_at IS NULL OR left_at > ?))
                """)
            .params(projectId, userId, today, today)
            .query(Boolean.class).single();
    }

    /** 사용자별 사번 묶음 (대표 사번 + 소속별 사번). 카드 소지자 확인용 */
    public Map<Long, Set<String>> empNos(Collection<Long> userIds) {
        Map<Long, Set<String>> m = new HashMap<>();
        if (userIds.isEmpty()) return m;
        List<Long> ids = List.copyOf(userIds);
        jdbc.sql("""
                SELECT user_id, emp_no FROM app_user WHERE user_id IN (:ids) AND emp_no IS NOT NULL
                UNION SELECT user_id, emp_no FROM app_user_affiliation WHERE user_id IN (:ids)
                """)
            .param("ids", ids)
            .query((rs, i) -> Map.entry(rs.getLong(1), rs.getString(2)))
            .list()
            .forEach(e -> m.computeIfAbsent(e.getKey(), k -> new HashSet<>()).add(e.getValue()));
        return m;
    }
}
