package com.example.projtrack.notify.repository;

import com.example.projtrack.notify.domain.NotificationPreference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface NotificationPreferenceRepository
        extends JpaRepository<NotificationPreference, NotificationPreference.Key> {

    List<NotificationPreference> findByUserIdInAndType(Collection<Long> userIds, String type);

    List<NotificationPreference> findByUserId(Long userId);
}
