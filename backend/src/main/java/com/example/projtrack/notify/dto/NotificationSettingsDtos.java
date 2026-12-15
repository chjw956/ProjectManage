package com.example.projtrack.notify.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;

/** 내 알림 설정·관리자 채널 상태 (slice-notify.md §F) */
public final class NotificationSettingsDtos {

    private NotificationSettingsDtos() {}

    @Schema(name = "NotificationChannelInfo")
    public record ChannelInfo(String channel, boolean available) {}

    @Schema(name = "NotificationSettingItem")
    public record SettingItem(String type, String label, boolean inApp, boolean mail, boolean messenger,
                              boolean mailLocked, boolean messengerLocked) {}

    @Schema(name = "NotificationSettings")
    public record Settings(List<ChannelInfo> channels, List<SettingItem> items) {}

    @Schema(name = "NotificationSettingChange")
    public record Change(@NotBlank String type, @NotBlank String channel, @NotNull Boolean enabled) {}

    @Schema(name = "UpdateNotificationSettingsRequest")
    public record UpdateRequest(@NotNull @Valid List<Change> items) {}

    @Schema(name = "NotificationChannelStatus")
    public record ChannelStatus(String channel, String mode, long pending, long failed, long sent24h, long failed24h,
                                String lastError, OffsetDateTime lastErrorAt) {}

    @Schema(name = "NotificationRetryResult")
    public record RetryResult(int requeued) {}

    /** @param to 받는 주소. 비우면 요청한 관리자 본인의 메일 */
    @Schema(name = "NotificationTestMailRequest")
    public record TestMailRequest(@jakarta.validation.constraints.Size(max = 320) String to) {}

    /** @param error 실패 이유 (SMTP 서버 응답 요약). 성공이면 null */
    @Schema(name = "NotificationTestMailResult")
    public record TestMailResult(boolean sent, String mode, String error) {}
}
