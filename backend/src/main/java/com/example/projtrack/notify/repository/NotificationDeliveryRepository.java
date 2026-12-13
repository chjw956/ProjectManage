package com.example.projtrack.notify.repository;

import com.example.projtrack.notify.domain.NotificationDelivery;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

public interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, Long> {

    @Query("""
        select d.deliveryId from NotificationDelivery d
        where d.status = 'PENDING' and d.nextAttemptAt <= :now and d.channel in :channels
        order by d.nextAttemptAt, d.deliveryId
        """)
    List<Long> findDueIds(OffsetDateTime now, Collection<String> channels, Pageable page);

    long countByChannelAndStatus(String channel, String status);

    long countByChannelAndStatusAndUpdatedAtAfter(String channel, String status, OffsetDateTime after);

    NotificationDelivery findFirstByChannelAndStatusOrderByUpdatedAtDesc(String channel, String status);

    List<NotificationDelivery> findByChannelAndStatus(String channel, String status);

    List<NotificationDelivery> findByNotificationId(Long notificationId);

    @Modifying
    @Query("delete from NotificationDelivery d where d.status in ('SENT', 'FAILED') and d.updatedAt < :before")
    int deleteFinishedBefore(OffsetDateTime before);
}
