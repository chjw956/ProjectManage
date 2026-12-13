package com.example.projtrack.weekly;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.policy.ProjectScope;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.repository.ProjectRepository;
import com.example.projtrack.weekly.domain.WeeklyUpdate;
import com.example.projtrack.weekly.dto.WeeklyDtos;
import com.example.projtrack.weekly.repository.WeeklyUpdateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 팀 주간 보고서 초안 (slice-collab-work §G).
 * 요청자가 조회할 수 있는 사업(참여 사업, 팀장이면 소관 부서 사업, PMO면 일반 사업 전체)의 그 주 업데이트를
 * 사업별로 모은 마크다운. AI 요약 없이 정리만 한다(요약은 6단계 LLM 허브).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class WeeklyReportService {

    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MM/dd");

    private final ProjectRepository projectRepo;
    private final WeeklyUpdateRepository weeklyRepo;
    private final AppUserRepository userRepo;
    private final ProjectAccessChecker accessChecker;
    private final Clock clock;

    public WeeklyDtos.Report report(String weekParam) {
        accessChecker.requireActiveUser();
        String week = weekParam == null || weekParam.isBlank() ? WeekCalculator.weekOf(LocalDate.now(clock)) : weekParam.strip();
        LocalDate monday = WeekCalculator.monday(week);
        LocalDate friday = monday.plusDays(4);

        List<Project> all = projectRepo.findAll();
        Map<Long, ProjectScope> scopes = accessChecker.scopeOf(all);
        List<Project> targets = all.stream()
            .filter(p -> scopes.getOrDefault(p.getProjectId(), ProjectScope.NONE).canRead())
            .filter(p -> !p.isArchived())
            .filter(p -> inWeek(p, monday, friday))
            .sorted(Comparator.comparing(Project::getName))
            .toList();

        Map<Long, WeeklyUpdate> updates = targets.isEmpty() ? Map.of()
            : weeklyRepo.findByWeekNoAndProjectIdIn(week, targets.stream().map(Project::getProjectId).toList()).stream()
                .collect(Collectors.toMap(WeeklyUpdate::getProjectId, Function.identity()));
        Map<Long, String> names = userRepo.findAllById(updates.values().stream()
                .map(WeeklyUpdate::getAuthorUserId).filter(Objects::nonNull).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(AppUser::getUserId, AppUser::getDisplayName));

        StringBuilder md = new StringBuilder();
        md.append("# 주간 보고 ").append(week).append(" (").append(monday.format(MD)).append(" ~ ").append(friday.format(MD)).append(")\n\n");
        md.append("작성 ").append(updates.size()).append("건 / 대상 ").append(targets.size()).append("건\n");

        List<String> missing = new ArrayList<>();
        for (Project p : targets) {
            WeeklyUpdate u = updates.get(p.getProjectId());
            if (u == null) {
                missing.add(p.getName());
                continue;
            }
            // 내용을 읽는 사업마다 권한 판정을 다시 거친다 (PMO 비참여 사업은 감사 로그)
            accessChecker.checkRead(p.getProjectId());
            md.append("\n## ").append(p.getName()).append("\n\n");
            List<String> meta = new ArrayList<>();
            if (p.getPhase() != null) meta.add("단계: " + p.getPhase());
            String author = u.getAuthorUserId() == null ? null : names.get(u.getAuthorUserId());
            if (author != null) meta.add("작성: " + author);
            if (!meta.isEmpty()) md.append("- ").append(String.join(" · ", meta)).append("\n");
            if (u.getStatusChange() != null) md.append("- 상태 변경: ").append(u.getStatusChange()).append("\n");
            section(md, "이번 주 한 일", u.getDoneText());
            section(md, "다음 주 할 일", u.getTodoText());
            section(md, "이슈·요청", u.getIssuesText());
        }
        if (!missing.isEmpty()) {
            md.append("\n## 미작성\n\n");
            missing.forEach(n -> md.append("- ").append(n).append("\n"));
        }
        return new WeeklyDtos.Report(week, monday, md.toString(), updates.size(), missing);
    }

    /** 그 주에 진행 중인 사업 (시작 전·종료 후 제외, 날짜 미정은 포함) */
    static boolean inWeek(Project p, LocalDate monday, LocalDate friday) {
        return (p.getEndDate() == null || !p.getEndDate().isBefore(monday))
            && (p.getStartDate() == null || !p.getStartDate().isAfter(friday));
    }

    private static void section(StringBuilder md, String title, String text) {
        if (text == null) return;
        md.append("\n**").append(title).append("**\n\n").append(text.strip()).append("\n");
    }
}
