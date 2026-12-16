package com.example.projtrack.nas;

import com.example.projtrack.auth.ProjectAccessChecker;
import com.example.projtrack.docqa.event.DocSourceChangedEvent;
import com.example.projtrack.nas.domain.ProjectFolder;
import com.example.projtrack.nas.dto.*;
import com.example.projtrack.nas.repository.ProjectFolderRepository;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
public class NasService {

    private final ProjectFolderRepository folderRepo;
    private final ProjectRepository projectRepo;
    private final ProjectAccessChecker accessChecker;
    private final NasProperties nasProps;
    private final NasFileRegistry registry;
    private final com.example.projtrack.history.HistoryRecorder history;
    private final org.springframework.context.ApplicationEventPublisher events;

    private static final DateTimeFormatter ISO_FORMATTER =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    // -------------------------------------------------------------------------
    // 폴더 CRUD
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ProjectFolderResponse> listFolders(Long projectId) {
        accessChecker.checkRead(projectId);
        return folderRepo.findByProjectProjectIdOrderBySortOrderAsc(projectId)
            .stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional
    public ProjectFolderResponse createFolder(Long projectId, String label, String nasPath, String description) {
        accessChecker.checkWrite(projectId);
        validatePath(nasPath);

        Project project = projectRepo.findById(projectId)
            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));

        int nextOrder = folderRepo.findByProjectProjectIdOrderBySortOrderAsc(projectId).size() + 1;

        ProjectFolder folder = new ProjectFolder();
        folder.setProject(project);
        folder.setLabel(label);
        folder.setNasPath(nasPath);
        folder.setDescription(description);
        folder.setSortOrder(nextOrder);

        ProjectFolder saved = folderRepo.save(folder);
        history.record(projectId, "FOLDER_CHANGED", "NAS 폴더 추가: " + label,
            null, folderState(saved), null, "FOLDER", saved.getFolderId());
        events.publishEvent(new DocSourceChangedEvent(projectId));
        return toResponse(saved);
    }

    @Transactional
    public ProjectFolderResponse updateFolder(Long projectId, Long folderId,
                                               String label, String nasPath, String description, int sortOrder) {
        accessChecker.checkWrite(projectId);
        validatePath(nasPath);

        ProjectFolder folder = folderRepo.findByFolderIdAndProjectProjectId(folderId, projectId)
            .orElseThrow(() -> new NoSuchElementException("Folder not found: " + folderId));

        var before = folderState(folder);
        folder.setLabel(label);
        folder.setNasPath(nasPath);
        folder.setDescription(description);
        folder.setSortOrder(sortOrder);

        ProjectFolder saved = folderRepo.save(folder);
        // 순서만 바뀌면 전·후가 같아 기록하지 않는다
        history.record(projectId, "FOLDER_CHANGED", "NAS 폴더 변경: " + label,
            before, folderState(saved), null, "FOLDER", saved.getFolderId());
        if (!before.get("path").equals(nasPath)) {
            events.publishEvent(new DocSourceChangedEvent(projectId));
        }
        return toResponse(saved);
    }

    @Transactional
    public void deleteFolder(Long projectId, Long folderId) {
        accessChecker.checkWrite(projectId);
        ProjectFolder folder = folderRepo.findByFolderIdAndProjectProjectId(folderId, projectId)
            .orElseThrow(() -> new NoSuchElementException("Folder not found: " + folderId));
        history.record(projectId, "FOLDER_CHANGED", "NAS 폴더 삭제: " + folder.getLabel(),
            folderState(folder), null, null, "FOLDER", folderId);
        folderRepo.delete(folder);
    }

    /**
     * 예산 자료 폴더 표시 (slice-evidence-qa.md §D·Q-5, 결정 T-3). 활성 PM만, 사유 선택.
     * 누가 어떤 본문 문단을 검색할 수 있는지가 바뀌므로 타임라인 FOLDER_CHANGED에 남기고, 색인의 민감 표시를 다시 매긴다.
     */
    @Transactional
    public ProjectFolderResponse setAmountSensitive(Long projectId, Long folderId, boolean sensitive, String reason) {
        accessChecker.checkActivePm(projectId);
        accessChecker.requireNotArchived(projectId);
        ProjectFolder folder = folderRepo.findByFolderIdAndProjectProjectId(folderId, projectId)
            .orElseThrow(() -> new NoSuchElementException("Folder not found: " + folderId));
        if (folder.isAmountSensitive() == sensitive) return toResponse(folder);
        folder.setAmountSensitive(sensitive);
        history.record(projectId, "FOLDER_CHANGED",
            "NAS 폴더 예산 자료 표시 " + (sensitive ? "켬" : "끔") + ": " + folder.getLabel(),
            java.util.Map.of("amountSensitive", !sensitive), java.util.Map.of("amountSensitive", sensitive),
            reason == null || reason.isBlank() ? null : reason.strip(), "FOLDER", folderId);
        events.publishEvent(new DocSourceChangedEvent(projectId));
        return toResponse(folderRepo.save(folder));
    }

    /** 폴더 변경 이력용 상태 (logging-review.md L-E). 정렬 순서는 넣지 않는다 */
    private static java.util.Map<String, Object> folderState(ProjectFolder f) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("label", f.getLabel());
        m.put("path", f.getNasPath());
        m.put("description", f.getDescription());
        return m;
    }

    // -------------------------------------------------------------------------
    // 파일 목록
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<NasFileInfo> listFiles(Long projectId, Long folderId) {
        accessChecker.checkRead(projectId);

        ProjectFolder folder = folderRepo.findByFolderIdAndProjectProjectId(folderId, projectId)
            .orElseThrow(() -> new NoSuchElementException("Folder not found: " + folderId));

        Path dir = Path.of(folder.getNasPath()).normalize();
        validatePath(dir.toString());

        if (!Files.exists(dir) || !Files.isDirectory(dir)) {
            return List.of();
        }

        try (var stream = Files.list(dir)) {
            return stream
                .filter(Files::isRegularFile)
                .sorted()
                .map(p -> {
                    String key = registry.register(projectId, p);
                    String ext = getExtension(p.getFileName().toString());
                    long size = fileSize(p);
                    String modified = fileModified(p);
                    return new NasFileInfo(p.getFileName().toString(), key, size, modified, ext, p.toString());
                })
                .toList();
        } catch (IOException e) {
            throw new RuntimeException("Failed to list files: " + dir, e);
        }
    }

    // -------------------------------------------------------------------------
    // 신규 파일 생성
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public CreatedFileResponse createNewFile(Long projectId, Long folderId, String name, String type) {
        accessChecker.checkWrite(projectId);

        ProjectFolder folder = folderRepo.findByFolderIdAndProjectProjectId(folderId, projectId)
            .orElseThrow(() -> new NoSuchElementException("Folder not found: " + folderId));

        Path dir = Path.of(folder.getNasPath()).normalize();
        validatePath(dir.toString());

        String filename = name.endsWith("." + type) ? name : name + "." + type;
        Path target = dir.resolve(filename);
        validatePath(target.toString());

        try {
            Files.createDirectories(dir);
            String templatePath = "templates/blank." + type;
            ClassPathResource resource = new ClassPathResource(templatePath);
            if (resource.exists()) {
                try (InputStream is = resource.getInputStream()) {
                    Files.copy(is, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } else {
                Files.createFile(target);
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to create file: " + target, e);
        }

        events.publishEvent(new DocSourceChangedEvent(projectId));
        return new CreatedFileResponse(registry.register(projectId, target), target.toString());
    }

    // -------------------------------------------------------------------------
    // 파일 키 → 경로 (브라우저 스트리밍)
    // -------------------------------------------------------------------------

    /** 브라우저의 파일 열기: 키에 연결된 사업의 조회 권한을 확인한다. */
    public Path openFileForRead(String key) {
        NasFileRegistry.Entry entry = registry.resolve(key);
        if (entry == null) {
            throw new NoSuchElementException("File not found for key: " + key);
        }
        validatePath(entry.path().toString());
        accessChecker.checkDownload(entry.projectId(), entry.path().getFileName().toString());
        return entry.path();
    }

    // -------------------------------------------------------------------------
    // 경로 보안 검증
    // -------------------------------------------------------------------------

    /**
     * 요청 경로가 허용된 루트 중 하나의 하위 경로인지 검증한다.
     * traversal 공격(../)을 차단하고 사내망 외 경로 접근을 방지한다.
     */
    public void validatePath(String path) {
        Path requested = Path.of(path).normalize();
        boolean allowed = nasProps.allowedRoots().stream()
            .anyMatch(root -> requested.startsWith(Path.of(root).normalize()));
        if (!allowed) {
            throw new InvalidNasPathException(path);
        }
    }

    // -------------------------------------------------------------------------
    // DTO 변환 / 유틸
    // -------------------------------------------------------------------------

    private ProjectFolderResponse toResponse(ProjectFolder f) {
        return new ProjectFolderResponse(
            f.getFolderId(),
            f.getProject().getProjectId(),
            f.getLabel(),
            f.getNasPath(),
            f.getDescription(),
            f.getSortOrder(),
            f.isAmountSensitive()
        );
    }

    private String getExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot >= 0 ? filename.substring(dot + 1).toLowerCase() : "";
    }

    private long fileSize(Path p) {
        try { return Files.size(p); } catch (IOException e) { return -1L; }
    }

    private String fileModified(Path p) {
        try {
            BasicFileAttributes attrs = Files.readAttributes(p, BasicFileAttributes.class);
            return OffsetDateTime
                .ofInstant(attrs.lastModifiedTime().toInstant(), ZoneId.of("Asia/Seoul"))
                .format(ISO_FORMATTER);
        } catch (IOException e) {
            return "";
        }
    }
}
