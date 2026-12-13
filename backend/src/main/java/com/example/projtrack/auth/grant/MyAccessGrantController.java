package com.example.projtrack.auth.grant;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "AccessGrant")
@RestController
@RequiredArgsConstructor
public class MyAccessGrantController {

    private final AccessGrantService service;

    @Operation(summary = "내가 보낸 기밀 열람 요청 전체 (PMO)")
    @GetMapping("/api/v1/access-grants/mine")
    public List<AccessGrantService.MyAccessGrant> mine() {
        return service.mine();
    }
}
