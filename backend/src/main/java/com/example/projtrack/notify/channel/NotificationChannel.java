package com.example.projtrack.notify.channel;

/**
 * 바깥 알림 채널 (slice-notify.md §B). 6b는 {@link LogChannel}(발송 대신 로그),
 * 6c에서 사내 SMTP·메신저 웹훅 구현을 붙인다. 실패하면 예외를 던진다 → 재시도.
 */
public interface NotificationChannel {

    /** {@link NotificationRouting#MAIL} 또는 {@link NotificationRouting#MESSENGER} */
    String id();

    void deliver(OutgoingMessage message) throws Exception;

    /** @param address 메일 주소 또는 메신저 ID. 로그에 남기지 않는다 */
    record OutgoingMessage(Long deliveryId, String address, String recipientUsername, String type,
                           String subject, String body) {}
}
