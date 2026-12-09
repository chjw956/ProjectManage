package com.example.projtrack.project.member;

import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.project.repository.ProjectMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/** 담당자·결정자 지정용: 그 사업의 활성 참여자인 재직 사용자만 받는다 (Task·이슈·결정 공통) */
@Component
@RequiredArgsConstructor
public class ParticipantLookup {

    private final ProjectMemberRepository memberRepo;
    private final AppUserRepository userRepo;
    private final Clock clock;

    public AppUser requireActiveParticipant(Long projectId, Long userId) {
        boolean member = memberRepo.findActiveByUserId(userId, LocalDate.now(clock)).stream()
            .anyMatch(m -> m.getProject().getProjectId().equals(projectId));
        AppUser user = userRepo.findById(userId).orElse(null);
        if (!member || user == null || !"ACTIVE".equals(user.getEmploymentStatus())) {
            throw new IllegalArgumentException("그 사업의 활성 참여자만 지정할 수 있습니다.");
        }
        return user;
    }
}
