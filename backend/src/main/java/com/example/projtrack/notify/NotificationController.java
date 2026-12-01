package com.example.projtrack.notify;

import com.example.projtrack.notify.dto.NotificationResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Notification", description = "앱 내 알림")
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService service;

    @Operation(operationId = "listNotifications", summary = "내 알림 목록")
    @GetMapping
    public List<NotificationResponse> list(@RequestParam(defaultValue = "false") boolean unread) {
        return service.listMine(unread);
    }

    @Operation(operationId = "markAllNotificationsRead", summary = "내 알림 모두 읽음 처리")
    @PatchMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead() {
        service.markAllRead();
    }

    @Operation(operationId = "markNotificationRead", summary = "알림 읽음 처리")
    @PatchMapping("/{notificationId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@PathVariable Long notificationId) {
        service.markRead(notificationId);
    }
}
