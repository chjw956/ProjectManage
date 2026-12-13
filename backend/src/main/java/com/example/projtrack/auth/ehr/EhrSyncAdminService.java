package com.example.projtrack.auth.ehr;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.auth.audit.AuditRecorder;
import java.util.LinkedHashMap;
import java.util.Map;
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
    private final AuditRecorder auditRecorder;

    public EhrSyncRunResponse runNow(boolean dryRun) {
        var admin = accessChecker.checkAdmin();
        EhrSyncRunResponse result = syncService.sync(dryRun);
        // 관리자가 직접 돌린 동기화는 누가 돌렸는지 감사 로그에 남긴다 (logging-review.md, 배치는 ehr_sync_run만)
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("dryRun", dryRun);
        detail.put("runId", result.runId());
        detail.put("status", result.status());
        auditRecorder.event(admin.userId(), admin.username(), "EHR_SYNC_RUN", null, detail);
        return result;
    }

    @Transactional(readOnly = true)
    public List<EhrSyncRunResponse> recentRuns() {
        accessChecker.checkAdmin();
        return runRepo.findTop20ByOrderByStartedAtDesc().stream().map(EhrSyncRunResponse::of).toList();
    }
}
