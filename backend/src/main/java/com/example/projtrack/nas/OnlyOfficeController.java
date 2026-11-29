package com.example.projtrack.nas;

import com.example.projtrack.nas.dto.OnlyOfficeConfigResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "OnlyOffice", description = "OnlyOffice 에디터 설정 및 저장 콜백 API")
@RestController
@RequestMapping("/api/v1/onlyoffice")
@RequiredArgsConstructor
public class OnlyOfficeController {

    private final OnlyOfficeService onlyOfficeService;

    @Operation(summary = "OnlyOffice 에디터 설정 반환 (key=UUID, mode=view|edit). view는 조회 권한, edit은 쓰기 권한 필요")
    @GetMapping("/config")
    public OnlyOfficeConfigResponse getConfig(@RequestParam String key,
                                              @RequestParam(defaultValue = "view") String mode) {
        return onlyOfficeService.buildConfig(key, mode);
    }

    /**
     * 저장 콜백 (문서 서버 → 백엔드). JWT 서명이 유효해야 하며 서명된 값만 사용한다.
     * OnlyOffice는 {"error": 0}을 성공으로 본다.
     */
    @Operation(operationId = "onlyOfficeCallback", summary = "OnlyOffice 저장 콜백 — JWT 검증 후 NAS 파일 덮어쓰기")
    @PostMapping("/callback")
    public Map<String, Integer> callback(@RequestParam String key,
                                         @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                                         @RequestBody Map<String, Object> body) {
        return Map.of("error", onlyOfficeService.handleCallback(key, body, authorization) ? 0 : 1);
    }
}
