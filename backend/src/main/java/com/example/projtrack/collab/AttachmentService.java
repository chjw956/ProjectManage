package com.example.projtrack.collab;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.collab.domain.DocumentLink;
import com.example.projtrack.collab.domain.DocumentRef;
import com.example.projtrack.collab.dto.CollabDtos.AttachmentResponse;
import com.example.projtrack.collab.repository.DocumentLinkRepository;
import com.example.projtrack.collab.repository.DocumentRefRepository;
import com.example.projtrack.nas.NasService;
import com.example.projtrack.nas.domain.ProjectFolder;
import com.example.projtrack.nas.repository.ProjectFolderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * 첨부 = 원본 위치 링크 (업로드·복제 없음, 원칙 "원본은 링크").
 * NAS 파일은 그 사업에 등록된 폴더 아래 경로만 받는다 (다른 사업 파일을 붙이지 못하게).
 */
@Service
@RequiredArgsConstructor
@Transactional
public class AttachmentService {

    private final ProjectAccessChecker accessChecker;
    private final TargetResolver targets;
    private final DocumentLinkRepository linkRepo;
    private final DocumentRefRepository refRepo;
    private final ProjectFolderRepository folderRepo;
    private final NasService nasService;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final com.example.projtrack.history.HistoryRecorder history;

    @Transactional(readOnly = true)
    public List<AttachmentResponse> list(Long projectId, String targetType, Long targetId) {
        accessChecker.checkRead(projectId);
        targets.require(targetType, targetId, projectId);
        return linkRepo.findAttached(targetType, targetId).stream().map(AttachmentService::toResponse).toList();
    }

    public AttachmentResponse add(Long projectId, String targetType, Long targetId,
                                  String title, String source, String location) {
        accessChecker.checkWrite(projectId);
        targets.require(targetType, targetId, projectId);
        String loc = location.strip();
        if ("NAS".equals(source)) {
            nasService.validatePath(loc);   // 허용 루트 밖이면 400
            Path p = Path.of(loc).normalize();
            boolean inProjectFolder = folderRepo.findByProjectProjectIdOrderBySortOrderAsc(projectId).stream()
                .map(ProjectFolder::getNasPath)
                .anyMatch(f -> p.startsWith(Path.of(f).normalize()));
            if (!inProjectFolder) {
                throw new IllegalArgumentException("이 사업에 등록된 NAS 폴더 아래 파일만 붙일 수 있습니다.");
            }
            loc = p.toString();
        } else {
            URI uri;
            try {
                uri = URI.create(loc);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("주소 형식이 올바르지 않습니다: " + loc);
            }
            if (uri.getScheme() == null || !(uri.getScheme().equals("http") || uri.getScheme().equals("https"))) {
                throw new IllegalArgumentException("URL은 http 또는 https만 붙일 수 있습니다.");
            }
        }

        DocumentLink d = new DocumentLink();
        d.setProjectId(projectId);
        d.setTitle(title.strip());
        d.setSource(source);
        d.setOriginalUrl(loc);
        d.setDocType(extension(loc));
        d.setRegisteredAt(LocalDate.now(clock));
        linkRepo.saveAndFlush(d);
        refRepo.save(new DocumentRef(d.getDocumentId(), targetType, targetId));
        refRepo.flush();
        recordLink(projectId, targetType, targetId, d, true);
        events.publishEvent(new AttachmentChangedEvent(projectId, targetType, targetId, true));
        return toResponse(d);
    }

    /** 대상에서 떼어 낸다. 다른 곳에 연결되지 않은 링크면 링크도 지운다 */
    public void remove(Long projectId, String targetType, Long targetId, Long documentId) {
        accessChecker.checkWrite(projectId);
        targets.require(targetType, targetId, projectId);
        DocumentRef ref = refRepo.findByDocumentIdAndRefTypeAndRefEntityId(documentId, targetType, targetId)
            .orElseThrow(() -> new NoSuchElementException("Attachment not found: " + documentId));
        linkRepo.findById(documentId).ifPresent(d -> recordLink(projectId, targetType, targetId, d, false));
        refRepo.delete(ref);
        refRepo.flush();
        if (refRepo.countByDocumentId(documentId) == 0) {
            linkRepo.deleteById(documentId);
        }
        events.publishEvent(new AttachmentChangedEvent(projectId, targetType, targetId, false));
    }

    /**
     * 문서 링크 붙이기·떼기 (logging-review.md L-E, 결정 L-7). 잦은 일이라 중요도 0(사업 홈 최근 동향에 안 보임),
     * 증빙 파일은 정산 근거라 1. 요약에는 문서 제목과 대상 이름만 넣는다.
     */
    private void recordLink(Long projectId, String targetType, Long targetId, DocumentLink d, boolean linked) {
        String targetName = targets.nameOf(targetType, targetId);
        String summary = (linked ? "문서 첨부: " : "문서 첨부 해제: ") + d.getTitle()
            + (targetName == null ? "" : " → " + targetName);
        java.util.Map<String, Object> state = new java.util.LinkedHashMap<>();
        state.put("documentId", d.getDocumentId());
        state.put("title", d.getTitle());
        state.put("source", d.getSource());
        state.put("location", d.getOriginalUrl());
        int importance = "EVIDENCE".equals(targetType)
            ? com.example.projtrack.history.HistoryRecorder.IMPORTANCE_NORMAL
            : com.example.projtrack.history.HistoryRecorder.IMPORTANCE_ROUTINE;
        history.record(projectId, linked ? "DOCUMENT_LINKED" : "DOCUMENT_UNLINKED", summary,
            linked ? null : state, linked ? state : null, null, targetType, targetId, importance);
    }

    private static AttachmentResponse toResponse(DocumentLink d) {
        return new AttachmentResponse(d.getDocumentId(), d.getTitle(), d.getSource(), d.getOriginalUrl(), d.getDocType());
    }

    private static String extension(String loc) {
        String name = loc.replaceAll("[?#].*$", "");
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        int dot = name.lastIndexOf('.');
        return dot > slash && dot < name.length() - 1 ? name.substring(dot + 1).toLowerCase() : null;
    }
}
