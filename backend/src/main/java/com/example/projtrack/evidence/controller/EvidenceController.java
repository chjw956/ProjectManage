package com.example.projtrack.evidence.controller;

import com.example.projtrack.evidence.EvidenceService;
import com.example.projtrack.evidence.EvidenceTypeService;
import com.example.projtrack.evidence.dto.EvidenceDtos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Tag(name = "Evidence", description = "증빙 체크리스트·유형·정산용 내보내기 (정부사업)")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class EvidenceController {

    private final EvidenceService evidenceService;
    private final EvidenceTypeService typeService;

    @Operation(operationId = "getEvidence",
        summary = "증빙 현황 (대상을 주면 그 대상의 체크리스트). 누락·요약은 서버 계산")
    @GetMapping("/projects/{projectId}/evidence")
    public EvidenceDtos.Overview overview(@PathVariable Long projectId,
                                          @RequestParam(required = false) String targetType,
                                          @RequestParam(required = false) Long targetId) {
        return evidenceService.overview(projectId, targetType, targetId);
    }

    @Operation(operationId = "addEvidence", summary = "대상에 증빙 유형 추가 (활성 PM)")
    @PostMapping("/projects/{projectId}/evidence")
    @ResponseStatus(HttpStatus.CREATED)
    public EvidenceDtos.Item add(@PathVariable Long projectId, @RequestBody @Valid EvidenceDtos.AddRequest req) {
        return evidenceService.add(projectId, req);
    }

    @Operation(operationId = "addDefaultEvidence", summary = "기본 증빙 넣기 (활성 PM, 대상을 비우면 사업 전체)")
    @PostMapping("/projects/{projectId}/evidence/defaults")
    public EvidenceDtos.DefaultsResult addDefaults(@PathVariable Long projectId,
                                                   @RequestBody(required = false) @Valid EvidenceDtos.DefaultsRequest req) {
        return evidenceService.addDefaults(projectId, req);
    }

    @Operation(operationId = "changeEvidenceStatus", summary = "증빙 상태 변경 (이동에 따라 권한·사유가 다름)")
    @PatchMapping("/projects/{projectId}/evidence/{itemId}/status")
    public EvidenceDtos.Item changeStatus(@PathVariable Long projectId, @PathVariable Long itemId,
                                          @RequestBody @Valid EvidenceDtos.StatusRequest req) {
        return evidenceService.changeStatus(projectId, itemId, req);
    }

    @Operation(operationId = "removeEvidence", summary = "체크리스트에서 빼기 (활성 PM, 확인완료는 불가)")
    @DeleteMapping("/projects/{projectId}/evidence/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable Long projectId, @PathVariable Long itemId) {
        evidenceService.remove(projectId, itemId);
    }

    @Operation(operationId = "exportEvidence", summary = "정산용 증빙 리스트 CSV (예산 금액 권한, 감사 로그)")
    @GetMapping(value = "/projects/{projectId}/evidence/export", produces = "text/csv")
    public ResponseEntity<byte[]> export(@PathVariable Long projectId) {
        byte[] body = evidenceService.exportCsv(projectId);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename("evidence-" + projectId + ".csv", StandardCharsets.UTF_8).build().toString())
            .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .body(body);
    }

    @Operation(operationId = "listEvidenceTypes", summary = "증빙 유형 코드표 (재직 사용자)")
    @GetMapping("/evidence-types")
    public List<EvidenceDtos.Type> types(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return typeService.list(includeInactive);
    }

    @Operation(operationId = "createEvidenceType", summary = "증빙 유형 등록 (PMO)")
    @PostMapping("/evidence-types")
    @ResponseStatus(HttpStatus.CREATED)
    public EvidenceDtos.Type createType(@RequestBody @Valid EvidenceDtos.TypeRequest req) {
        return typeService.create(req);
    }

    @Operation(operationId = "updateEvidenceType", summary = "증빙 유형 수정·사용 중지 (PMO, 코드는 그대로)")
    @PutMapping("/evidence-types/{typeId}")
    public EvidenceDtos.Type updateType(@PathVariable Long typeId, @RequestBody @Valid EvidenceDtos.TypeRequest req) {
        return typeService.update(typeId, req);
    }
}
