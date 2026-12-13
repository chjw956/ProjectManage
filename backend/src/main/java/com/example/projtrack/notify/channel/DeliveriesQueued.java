package com.example.projtrack.notify.channel;

import java.util.List;

/** 알림과 함께 발송 대기를 넣었다 → 커밋 뒤 바로 보낸다 */
public record DeliveriesQueued(List<Long> deliveryIds) {}
