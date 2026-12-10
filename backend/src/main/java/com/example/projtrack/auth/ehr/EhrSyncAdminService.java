package com.example.projtrack.auth.ehr;

import com.example.projtrack.auth.ProjectAccessChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class EhrSyncAdminService {

    private final ProjectAccessChecker accessChecker;
    private final EhrSyncService syncService;
    private final EhrSyncRunRepository runRepo;

    public EhrSyncRunResponse runNow(boolean dryRun) {
        accessChecker.checkAdmin();
        return syncService.sync(dryRun);
    }

    @Transactional(readOnly = true)
    public List<EhrSyncRunResponse> recentRuns() {
        accessChecker.checkAdmin();
        return runRepo.findTop20ByOrderByStartedAtDesc().stream().map(EhrSyncRunResponse::of).toList();
    }
}
