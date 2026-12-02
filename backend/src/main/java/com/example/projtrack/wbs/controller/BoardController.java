package com.example.projtrack.wbs.controller;

import com.example.projtrack.wbs.BoardService;
import com.example.projtrack.wbs.dto.BoardResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Board", description = "칸반 보드")
@RestController
@RequiredArgsConstructor
public class BoardController {

    private final BoardService boardService;

    @Operation(operationId = "getBoard", summary = "칸반 보드 카드 (완료는 최근 14일, includeAllDone=true면 전체)")
    @GetMapping("/api/v1/projects/{projectId}/board")
    public BoardResponse board(@PathVariable Long projectId,
                               @RequestParam(defaultValue = "false") boolean includeAllDone) {
        return boardService.board(projectId, includeAllDone);
    }
}
