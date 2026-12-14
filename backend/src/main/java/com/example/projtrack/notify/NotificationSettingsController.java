package com.example.projtrack.notify;

import com.example.projtrack.notify.dto.NotificationSettingsDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Notification", description = "알림 수신 설정·채널 상태")
@RestController
@RequiredArgsConstructor
public class NotificationSettingsController {

    private final NotificationSettingsService service;

    @Operation(operationId = "getNotificationSettings", summary = "내 알림 수신 설정")
    @GetMapping("/api/v1/me/notification-settings")
    public Settings mine() {
        return service.mine();
    }

    @Operation(operationId = "updateNotificationSettings", summary = "내 알림 수신 설정 변경")
    @PutMapping("/api/v1/me/notification-settings")
    public Settings update(@Valid @RequestBody UpdateRequest req) {
        return service.update(req);
    }

    @Operation(operationId = "listNotificationChannels", summary = "알림 채널 상태 (SYS_ADMIN)")
    @GetMapping("/api/v1/admin/notification-channels")
    public List<ChannelStatus> channels() {
        return service.channelStatus();
    }

    @Operation(operationId = "retryFailedNotifications", summary = "실패한 알림 다시 보내기 (SYS_ADMIN)")
    @PostMapping("/api/v1/admin/notification-channels/{channel}/retry-failed")
    public RetryResult retryFailed(@PathVariable String channel) {
        return service.retryFailed(channel);
    }

    @Operation(operationId = "sendTestMail", summary = "테스트 메일 보내기 (SYS_ADMIN)")
    @PostMapping("/api/v1/admin/notification-channels/MAIL/test")
    public TestMailResult testMail(@Valid @RequestBody(required = false) TestMailRequest req) {
        return service.testMail(req == null ? new TestMailRequest(null) : req);
    }
}
