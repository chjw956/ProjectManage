package com.example.projtrack.history.repository;

import com.example.projtrack.history.domain.Decision;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DecisionRepository extends JpaRepository<Decision, Long> {

    List<Decision> findByProjectIdOrderByDecisionDateDescDecisionIdDesc(Long projectId);

    Optional<Decision> findBySuccessorId(Long successorId);
}
