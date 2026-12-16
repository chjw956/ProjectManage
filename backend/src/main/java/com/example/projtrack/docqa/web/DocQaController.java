package com.example.projtrack.docqa.web;

import com.example.projtrack.docqa.index.DocIndexService;
import com.example.projtrack.docqa.search.DocQaService;
import com.example.projtrack.docqa.web.DocQaDtos.AdminStatus;
import com.example.projtrack.docqa.web.DocQaDtos.AmountSensitiveRequest;
import com.example.projtrack.docqa.web.DocQaDtos.AskRequest;
import com.example.projtrack.docqa.web.DocQaDtos.AskResponse;
import com.example.projtrack.docqa.web.DocQaDtos.FileResponse;
import com.example.projtrack.docqa.web.DocQaDtos.StatusResponse;
import com.example.projtrack.nas.NasService;
import com.example.projtrack.nas.dto.ProjectFolderResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 증적 챗봇 API (slice-evidence-qa.md §F, docs/api.md "증적 챗봇") */
@Tag(name = "DocQa", description = "증적 챗봇: 규칙 응답·본문 검색·색인 현황")
@RestController
@RequiredArgsConstructor
public class DocQaController {

    private final DocQaService service;
    private final NasService nasService;

    @Operation(summary = "증적 챗봇에 묻기 (규칙 응답 또는 파일 본문 검색)")
    @PostMapping("/api/v1/projects/{projectId}/docqa/ask")
    public AskResponse ask(@PathVariable Long projectId, @RequestBody @Valid AskRequest req) {
        return service.ask(projectId, req.question(), req.action());
    }

    @Operation(summary = "색인 현황")
    @GetMapping("/api/v1/projects/{projectId}/docqa/status")
    public StatusResponse status(@PathVariable Long projectId) {
        return service.status(projectId);
    }

    @Operation(summary = "색인되지 않은 파일 (활성 PM)")
    @GetMapping("/api/v1/projects/{projectId}/docqa/files")
    public List<FileResponse> files(@PathVariable Long projectId, @RequestParam(defaultValue = "FAILED") String status) {
        return service.problemFiles(projectId, status);
    }

    @Operation(summary = "사업 전체 다시 색인 (활성 PM)")
    @PostMapping("/api/v1/projects/{projectId}/docqa/reindex")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void reindex(@PathVariable Long projectId) {
        service.reindex(projectId);
    }

    @Operation(summary = "예산 자료 폴더 표시 (활성 PM)")
    @PatchMapping("/api/v1/projects/{projectId}/folders/{folderId}/amount-sensitive")
    public ProjectFolderResponse amountSensitive(@PathVariable Long projectId, @PathVariable Long folderId,
                                                 @RequestBody @Valid AmountSensitiveRequest req) {
        return nasService.setAmountSensitive(projectId, folderId, req.amountSensitive(), req.reason());
    }

    @Operation(summary = "관리자: 사업별 색인 건수 (SYS_ADMIN)")
    @GetMapping("/api/v1/admin/docqa")
    public AdminStatus adminStatus() {
        return service.adminStatus();
    }

    @Operation(summary = "관리자: 첫 색인 전 미리보기 — 파일 수·형식·크기만 (SYS_ADMIN)")
    @PostMapping("/api/v1/admin/docqa/estimate")
    public DocIndexService.Estimate estimate() {
        return service.estimate();
    }
}
