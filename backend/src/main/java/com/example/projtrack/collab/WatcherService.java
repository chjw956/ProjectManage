package com.example.projtrack.collab;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.auth.repository.AppUserRepository;
import com.example.projtrack.collab.domain.Watcher;
import com.example.projtrack.collab.dto.CollabDtos.UserRef;
import com.example.projtrack.collab.repository.WatcherRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 관찰자: 담당자·댓글 작성자·멘션된 사람은 자동 등록, 누구나 본인 등록·해제 */
@Service
@RequiredArgsConstructor
@Transactional
public class WatcherService {

    private final ProjectAccessChecker accessChecker;
    private final TargetResolver targets;
    private final WatcherRepository repo;
    private final AppUserRepository userRepo;

    @Transactional(readOnly = true)
    public List<UserRef> list(Long projectId, String targetType, Long targetId) {
        accessChecker.checkRead(projectId);
        targets.require(targetType, targetId, projectId);
        var ids = repo.findByTargetTypeAndTargetId(targetType, targetId).stream().map(Watcher::getUserId).toList();
        return userRepo.findAllById(ids).stream()
            .map(u -> new UserRef(u.getUserId(), u.getUsername(), u.getDisplayName())).toList();
    }

    /** 본인 관찰 등록·해제 */
    public void setMine(Long projectId, String targetType, Long targetId, boolean watching) {
        accessChecker.checkRead(projectId);
        targets.require(targetType, targetId, projectId);
        Long me = accessChecker.requireActiveUser().userId();
        if (watching) {
            add(projectId, targetType, targetId, me);
        } else {
            repo.deleteById(new Watcher.Key(targetType, targetId, me));
        }
    }

    /** 자동 등록 (서비스 내부용, 권한 검사는 호출자가 한다) */
    public void add(Long projectId, String targetType, Long targetId, Long userId) {
        if (userId != null && !repo.existsByTargetTypeAndTargetIdAndUserId(targetType, targetId, userId)) {
            repo.save(new Watcher(projectId, targetType, targetId, userId));
        }
    }

    List<Long> watcherIds(String targetType, Long targetId) {
        return repo.findByTargetTypeAndTargetId(targetType, targetId).stream().map(Watcher::getUserId).toList();
    }

    static UserRef ref(AppUser u) {
        return new UserRef(u.getUserId(), u.getUsername(), u.getDisplayName());
    }
}
