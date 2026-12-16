package com.example.projtrack.docqa.index;

import com.example.projtrack.collab.AttachmentChangedEvent;
import com.example.projtrack.docqa.event.DocSourceChangedEvent;
import com.example.projtrack.project.ProjectSecurityChangedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Set;

/** 색인 계기 (slice-evidence-qa.md §A). 색인 실패가 원래 작업(폴더·첨부·저장)을 막지 않게 커밋 뒤에 처리한다 */
@Component
@RequiredArgsConstructor
public class DocIndexListener {

    /** 금액 민감 판정(Q-5 1)에 쓰는 첨부 대상 */
    private static final Set<String> SENSITIVE_TARGETS = Set.of("PAYMENT", "EVIDENCE");

    private final DocIndexService service;

    /** 기밀 전환: 같은 트랜잭션에서 지운다. 보안등급 변경이 롤백되면 삭제도 롤백 */
    @EventListener
    public void onSecurityChanged(ProjectSecurityChangedEvent e) {
        if ("SECRET".equals(e.after()) && !"SECRET".equals(e.before())) {
            service.purgeProject(e.projectId());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSourceChanged(DocSourceChangedEvent e) {
        service.requestScan(e.projectId());
    }

    /** 집행 항목·증빙에 NAS 파일을 붙이거나 떼면 금액 민감 표시가 바뀐다 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAttachmentChanged(AttachmentChangedEvent e) {
        if (SENSITIVE_TARGETS.contains(e.targetType())) service.requestScan(e.projectId());
    }
}
