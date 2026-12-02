package com.example.projtrack.collab.repository;

import com.example.projtrack.collab.domain.Watcher;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface WatcherRepository extends JpaRepository<Watcher, Watcher.Key> {

    List<Watcher> findByTargetTypeAndTargetId(String targetType, Long targetId);

    boolean existsByTargetTypeAndTargetIdAndUserId(String targetType, Long targetId, Long userId);

    void deleteByTargetTypeAndTargetIdIn(String targetType, Collection<Long> targetIds);
}
