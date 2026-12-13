package com.example.projtrack.briefing.repository;

import com.example.projtrack.briefing.domain.ProjectBriefing;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectBriefingRepository extends JpaRepository<ProjectBriefing, Long> {

    List<ProjectBriefing> findByProjectIdOrderByPinnedAtDescBriefingIdDesc(Long projectId, Pageable pageable);
}
