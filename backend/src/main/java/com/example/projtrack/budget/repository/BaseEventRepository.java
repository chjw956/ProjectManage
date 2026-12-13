package com.example.projtrack.budget.repository;

import com.example.projtrack.budget.domain.BaseEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BaseEventRepository extends JpaRepository<BaseEvent, Long> {

    Optional<BaseEvent> findByProjectId(Long projectId);
}
