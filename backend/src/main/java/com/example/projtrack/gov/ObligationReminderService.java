package com.example.projtrack.gov;

import com.example.projtrack.gov.domain.GovGrant;
import com.example.projtrack.gov.domain.Obligation;
import com.example.projtrack.gov.repository.GovGrantRepository;
import com.example.projtrack.gov.repository.ObligationRepository;
import com.example.projtrack.notify.NotificationService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 의무 일정 마감 알림 (slice-evidence.md §B, 결정 V-4). 스케줄러가 매일 부른다.
 * 미완료 의무 일정의 D-30·D-14·D-7에 그 사업 활성 PM에게 OBLIGATION_DUE.
 * 같은 의무 일정·같은 단계는 한 번만(obligation_reminder). 놓친 날은 가장 가까운 단계 하나만 보낸다.
 * 사용자 요청이 아니므로 권한 검사 없음.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ObligationReminderService {

    private final ObligationRepository obligationRepo;
    private final GovGrantRepository grantRepo;
    private final ProjectRepository projectRepo;
    private final ProjectMemberRepository memberRepo;
    private final NotificationService notificationService;
    private final JdbcTemplate jdbc;

    /** @return 보낸 알림 건수(의무 일정 기준) */
    @Transactional
    public int remind(LocalDate today) {
        int maxDays = ObligationCalculator.REMINDER_DAYS.getFirst();
        List<Obligation> open = obligationRepo.findByDoneDateIsNullAndDeadlineBetween(today, today.plusDays(maxDays));
        if (open.isEmpty()) return 0;

        Map<Long, GovGrant> grants = grantRepo.findAllById(open.stream().map(Obligation::getGrantId).distinct().toList())
            .stream().collect(Collectors.toMap(GovGrant::getGrantId, Function.identity()));
        Map<Long, Project> projects = projectRepo.findAllById(grants.values().stream().map(GovGrant::getProjectId).toList())
            .stream().collect(Collectors.toMap(Project::getProjectId, Function.identity()));
        Map<Long, Set<Integer>> sent = sentStages(open.stream().map(Obligation::getObligationId).toList());

        int count = 0;
        for (Obligation o : open) {
            Integer stage = ObligationCalculator.reminderStage(o.getDeadline(), o.getDoneDate(), today,
                sent.getOrDefault(o.getObligationId(), Set.of()));
            if (stage == null) continue;
            Project p = projects.get(grants.get(o.getGrantId()).getProjectId());
            if (p.isArchived()) continue;   // 보관 사업은 알림 제외 (기록도 남기지 않아 해제하면 다시 보낸다)
            List<Long> pms = memberRepo.findActiveByProjectAndRole(p.getProjectId(), "PM", today).stream()
                .map(m -> m.getUserId()).distinct().toList();
            // 보낸 기록은 PM이 없어도 남긴다 (PM이 지정된 뒤 지난 단계를 몰아서 보내지 않게)
            jdbc.update("INSERT INTO obligation_reminder (obligation_id, days_before) VALUES (?, ?) ON CONFLICT DO NOTHING",
                o.getObligationId(), stage);
            if (pms.isEmpty()) continue;
            long left = -ObligationCalculator.dDay(o.getDeadline(), today);
            notificationService.send(pms, p.getProjectId(), "OBLIGATION_DUE",
                "'" + p.getName() + "' " + ObligationService.label(o.getType()) + " 기한 D-" + left
                    + ": " + o.getTitle() + " (" + o.getDeadline() + ")");
            count++;
        }
        log.info("의무 일정 마감 알림: {} 기준 {}건", today, count);
        return count;
    }

    private Map<Long, Set<Integer>> sentStages(List<Long> ids) {
        Map<Long, Set<Integer>> m = new HashMap<>();
        if (ids.isEmpty()) return m;
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        jdbc.query("SELECT obligation_id, days_before FROM obligation_reminder WHERE obligation_id IN (" + in + ")",
            rs -> {
                m.computeIfAbsent(rs.getLong(1), k -> new HashSet<>()).add(rs.getInt(2));
            });
        return m;
    }
}
