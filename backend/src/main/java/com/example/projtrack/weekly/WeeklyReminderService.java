package com.example.projtrack.weekly;

import com.example.projtrack.notify.NotificationService;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.weekly.repository.WeeklyUpdateRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 주간 업데이트 미작성 알림 (slice-collab-work §G). 스케줄러가 매주 금요일 15:00에 부른다.
 * 그 주 업데이트가 없는, 진행 중인 사업의 활성 PM에게 WEEKLY_REMINDER. 사용자 요청이 아니므로 권한 검사 없음.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeeklyReminderService {

    private final ProjectRepository projectRepo;
    private final ProjectMemberRepository memberRepo;
    private final WeeklyUpdateRepository weeklyRepo;
    private final NotificationService notificationService;

    /** @return 알림을 보낸 사업 수 */
    @Transactional
    public int remindMissing(LocalDate today) {
        String week = WeekCalculator.weekOf(today);
        LocalDate monday = WeekCalculator.monday(week);
        List<Project> running = projectRepo.findAll().stream()
            .filter(p -> !p.isArchived())   // 보관 사업은 알림 제외
            .filter(p -> WeeklyReportService.inWeek(p, monday, today))
            .toList();
        if (running.isEmpty()) return 0;
        Set<Long> submitted = weeklyRepo.findByWeekNoAndProjectIdIn(week, running.stream().map(Project::getProjectId).toList())
            .stream().map(u -> u.getProjectId()).collect(Collectors.toSet());

        int sent = 0;
        for (Project p : running) {
            if (submitted.contains(p.getProjectId())) continue;
            List<Long> pms = memberRepo.findActiveByProjectAndRole(p.getProjectId(), "PM", today).stream()
                .map(m -> m.getUserId()).distinct().toList();
            if (pms.isEmpty()) continue;
            notificationService.send(pms, p.getProjectId(), "WEEKLY_REMINDER",
                "'" + p.getName() + "' 이번 주(" + week + ") 주간 업데이트가 아직 없습니다.");
            sent++;
        }
        log.info("주간 업데이트 미작성 알림: week={}, 사업 {}건", week, sent);
        return sent;
    }
}
