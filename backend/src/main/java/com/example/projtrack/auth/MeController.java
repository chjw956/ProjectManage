package com.example.projtrack.auth;

import com.example.projtrack.auth.dto.MeResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Me", description = "현재 사용자")
@RestController
@RequiredArgsConstructor
public class MeController {

    private final MeService meService;

    @Operation(summary = "현재 사용자 정보")
    @GetMapping("/api/v1/me")
    public MeResponse me() {
        return meService.me();
    }
}
