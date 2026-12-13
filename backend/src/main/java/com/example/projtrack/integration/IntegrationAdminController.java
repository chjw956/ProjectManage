package com.example.projtrack.integration;

import com.example.projtrack.auth.ProjectAccessChecker;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 콘솔 "연동" 탭 (SYS_ADMIN, slice-integration.md §F). 토큰·해시는 내보내지 않는다 */
@Tag(name = "Admin")
@RestController
@RequiredArgsConstructor
public class IntegrationAdminController {

    private final IntegrationProperties props;
    private final ProjectAccessChecker accessChecker;

    @Schema(name = "IntegrationClientInfo")
    public record ClientInfo(String id, List<String> scopes, boolean tokenConfigured) {}

    @Operation(summary = "등록된 연동 클라이언트 (SYS_ADMIN)")
    @GetMapping("/api/v1/admin/integration-clients")
    public List<ClientInfo> listIntegrationClients() {
        accessChecker.checkAdmin();
        return props.clients().stream()
            .map(c -> new ClientInfo(c.id(), c.scopes().stream().sorted().toList(),
                c.tokenSha256() != null && c.tokenSha256().strip().length() == 64))
            .toList();
    }
}
