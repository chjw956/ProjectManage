package com.example.projtrack.template;

import com.example.projtrack.template.dto.TemplateDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@Tag(name = "ProjectTemplate", description = "사업 템플릿 (편집은 PMO)")
@RestController
@RequiredArgsConstructor
public class TemplateController {

    private final TemplateService service;

    @Operation(summary = "템플릿 목록 (사용 안 함 포함은 PMO만)")
    @GetMapping("/api/v1/project-templates")
    public List<TemplateSummary> listTemplates(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return service.list(includeInactive);
    }

    @Operation(summary = "템플릿 상세 (항목)")
    @GetMapping("/api/v1/project-templates/{templateId}")
    public TemplateDetail getTemplate(@PathVariable Long templateId) {
        return service.get(templateId);
    }

    @Operation(summary = "미리 보기: 기준일(협약 시작일)·기간으로 실제 날짜 계산")
    @GetMapping("/api/v1/project-templates/{templateId}/preview")
    public TemplatePreview previewTemplate(@PathVariable Long templateId,
                                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
                                   @RequestParam(required = false) Integer months,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end) {
        return service.preview(templateId, start, months, end);
    }

    @Operation(summary = "템플릿 생성 (PMO)")
    @PostMapping("/api/v1/project-templates")
    @ResponseStatus(HttpStatus.CREATED)
    public TemplateDetail createTemplate(@RequestBody TemplateRequest req) {
        return service.create(req);
    }

    @Operation(summary = "템플릿 수정 (PMO). items를 보내면 항목을 통째로 바꾼다")
    @PutMapping("/api/v1/project-templates/{templateId}")
    public TemplateDetail updateTemplate(@PathVariable Long templateId, @RequestBody TemplateRequest req) {
        return service.update(templateId, req);
    }

    @Operation(summary = "템플릿 복제 (PMO, 사용 안 함으로)")
    @PostMapping("/api/v1/project-templates/{templateId}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public TemplateDetail copyTemplate(@PathVariable Long templateId) {
        return service.copy(templateId);
    }

    @Operation(summary = "기존 사업에서 템플릿 초안 만들기 (PMO, 기밀 제외)")
    @PostMapping("/api/v1/projects/{projectId}/template")
    @ResponseStatus(HttpStatus.CREATED)
    public TemplateDetail templateFromProject(@PathVariable Long projectId, @RequestBody(required = false) TemplateFromProjectRequest req) {
        return service.fromProject(projectId, req);
    }
}
