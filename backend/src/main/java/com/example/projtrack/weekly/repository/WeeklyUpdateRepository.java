package com.example.projtrack.weekly.repository;

import com.example.projtrack.weekly.domain.WeeklyUpdate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WeeklyUpdateRepository extends JpaRepository<WeeklyUpdate, Long> {

    Optional<WeeklyUpdate> findByProjectIdAndWeekNo(Long projectId, String weekNo);

    List<WeeklyUpdate> findTop12ByProjectIdOrderByWeekNoDesc(Long projectId);

    List<WeeklyUpdate> findByWeekNoAndProjectIdIn(String weekNo, Collection<Long> projectIds);
}
