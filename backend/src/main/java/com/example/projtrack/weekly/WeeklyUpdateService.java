package com.example.projtrack.weekly;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.auth.CurrentUserProvider;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.history.HistoryRecorder;
import com.example.projtrack.history.domain.TimelineEvent;
import com.example.projtrack.weekly.domain.WeeklyUpdate;
import com.example.projtrack.weekly.dto.WeeklyDtos;
import com.example.projtrack.weekly.repository.WeeklyUpdateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 주간 업데이트 (design 4.7, slice-collab-work §G).
 * 사업·ISO 주차당 1건. 처음 제출하면 타임라인 WEEKLY(중요도 2). 같은 주에 다시 내면 내용을 고치고,
 * 이벤트는 고치지 않는다는 규칙(history-logging 6)에 따라 "수정" 이벤트를 중요도 0으로 덧붙인다(사업 홈에는 안 보임).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class WeeklyUpdateService {

    static final int SUMMARY_MAX = 80;

    private final WeeklyUpdateRepository weeklyRepo;
    private final HistoryRecorder recorder;
    private final ProjectAccessChecker accessChecker;
    private final CurrentUserProvider currentUser;
    private final AppUserRepository userRepo;
    private final Clock clock;

    public WeeklyDtos.Overview overview(Long projectId) {
        accessChecker.checkRead(projectId);
        String week = WeekCalculator.weekOf(LocalDate.now(clock));
        List<WeeklyUpdate> recent = weeklyRepo.findTop12ByProjectIdOrderByWeekNoDesc(projectId);
        Map<Long, String> names = names(recent);
        List<WeeklyDtos.Update> history = recent.stream().map(u -> toDto(u, names)).toList();
        WeeklyDtos.Update current = history.stream().filter(u -> week.equals(u.week())).findFirst().orElse(null);
        return new WeeklyDtos.Overview(week, WeekCalculator.monday(week), current, history);
    }

    @Transactional
    public WeeklyDtos.Update submit(Long projectId, WeeklyDtos.Submit req) {
        accessChecker.checkWrite(projectId);
        LocalDate today = LocalDate.now(clock);
        String thisWeek = WeekCalculator.weekOf(today);
        String week = req.week() == null || req.week().isBlank() ? thisWeek : req.week().strip();
        WeekCalculator.monday(week);  // 형식 검사
        if (!week.equals(thisWeek) && !week.equals(WeekCalculator.previous(thisWeek))) {
            throw new IllegalArgumentException("이번 주와 지난주 업데이트만 작성할 수 있습니다.");
        }
        String done = blankToNull(req.doneText());
        String todo = blankToNull(req.todoText());
        if (done == null && todo == null) {
            throw new IllegalArgumentException("이번 주 한 일이나 다음 주 할 일 중 하나는 적어 주세요.");
        }

        WeeklyUpdate u = weeklyRepo.findByProjectIdAndWeekNo(projectId, week).orElse(null);
        boolean first = u == null;
        if (first) {
            u = new WeeklyUpdate();
            u.setProjectId(projectId);
            u.setWeekNo(week);
        }
        u.setDoneText(done);
        u.setTodoText(todo);
        u.setIssuesText(blankToNull(req.issuesText()));
        u.setStatusChange(blankToNull(req.statusChange()));
        u.setAuthorUserId(currentUser.currentAppUser().map(AppUser::getUserId).orElse(null));
        weeklyRepo.saveAndFlush(u);

        String summary = summary(u);
        if (first || u.getEventId() == null) {
            TimelineEvent ev = recorder.record(projectId, "WEEKLY", summary, null, null, null,
                "WEEKLY", u.getUpdateId(), HistoryRecorder.IMPORTANCE_MAJOR);
            if (ev != null) u.setEventId(ev.getEventId());
        } else {
            recorder.record(projectId, "WEEKLY", summary.replaceFirst("\\): ", ") 수정: "), null, null, null,
                "WEEKLY", u.getUpdateId(), HistoryRecorder.IMPORTANCE_ROUTINE);
        }
        return toDto(u, names(List.of(u)));
    }

    /** 타임라인 요약: "주간 업데이트(2026-W49): 한 일 첫 줄" (80자) */
    static String summary(WeeklyUpdate u) {
        String body = u.getDoneText() != null ? u.getDoneText() : "할 일: " + u.getTodoText();
        String first = body.lines().map(String::strip).filter(l -> !l.isEmpty()).findFirst().orElse("");
        first = first.replaceFirst("^[-*•]\\s*", "");
        if (first.length() > SUMMARY_MAX) first = first.substring(0, SUMMARY_MAX - 1) + "…";
        return "주간 업데이트(" + u.getWeekNo() + "): " + first;
    }

    private Map<Long, String> names(Collection<WeeklyUpdate> updates) {
        Set<Long> ids = updates.stream().map(WeeklyUpdate::getAuthorUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        return userRepo.findAllById(ids).stream().collect(Collectors.toMap(AppUser::getUserId, AppUser::getDisplayName));
    }

    static WeeklyDtos.Update toDto(WeeklyUpdate u, Map<Long, String> names) {
        return new WeeklyDtos.Update(u.getUpdateId(), u.getWeekNo(), WeekCalculator.monday(u.getWeekNo()),
            u.getDoneText(), u.getTodoText(), u.getIssuesText(), u.getStatusChange(),
            u.getAuthorUserId() == null ? u.getCreatedBy() : names.get(u.getAuthorUserId()),
            u.getCreatedAt(), u.getUpdatedAt());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

}
