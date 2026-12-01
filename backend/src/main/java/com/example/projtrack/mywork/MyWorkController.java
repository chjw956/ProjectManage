package com.example.projtrack.mywork;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "MyWork", description = "내 업무")
@RestController
@RequiredArgsConstructor
public class MyWorkController {

    private final MyWorkService service;

    @Operation(summary = "내 업무: 배정 업무, 7일 내 마감, 내가 PM인 사업의 위험 신호")
    @GetMapping("/api/v1/me/work")
    public MyWorkResponse myWork() {
        return service.myWork();
    }
}
