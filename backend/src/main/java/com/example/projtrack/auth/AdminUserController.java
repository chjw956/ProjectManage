package com.example.projtrack.auth;

import com.example.projtrack.auth.dto.AdminUserResponse;
import com.example.projtrack.auth.dto.SetRolesRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Admin Users", description = "사용자·전역 역할 관리 (SYS_ADMIN 전용)")
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final AdminUserService service;

    @Operation(operationId = "searchAdminUsers", summary = "사용자 검색 (이름·계정·부서, 최대 200건)")
    @GetMapping
    public List<AdminUserResponse> search(@RequestParam(required = false) String q) {
        return service.search(q);
    }

    @Operation(operationId = "setUserRoles", summary = "전역 역할 지정 (사유 필수, 감사 로그)")
    @PutMapping("/{userId}/roles")
    public AdminUserResponse setRoles(@PathVariable Long userId, @RequestBody @Valid SetRolesRequest req) {
        return service.setRoles(userId, req.roles(), req.reason());
    }
}
