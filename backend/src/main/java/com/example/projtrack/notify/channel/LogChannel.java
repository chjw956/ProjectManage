package com.example.projtrack.notify.channel;

import lombok.extern.slf4j.Slf4j;

/**
 * 가짜 채널 (6b, 결정 N-7): 보내는 대신 받는 사람 계정·유형·제목만 INFO 로그로 남긴다.
 * 주소·본문은 남기지 않는다.
 */
@Slf4j
public class LogChannel implements NotificationChannel {

    private final String id;

    public LogChannel(String id) {
        this.id = id;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public void deliver(OutgoingMessage m) {
        log.info("[가짜 {}] 발송: delivery={}, to={}, type={}, subject={}", id, m.deliveryId(),
            m.recipientUsername(), m.type(), m.subject());
    }
}
