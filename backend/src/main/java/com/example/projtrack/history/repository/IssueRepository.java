package com.example.projtrack.history.repository;

import com.example.projtrack.history.domain.Issue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface IssueRepository extends JpaRepository<Issue, Long> {

    /** 열린 이슈 목록 (CLOSED 제외) — 사업 홈 요약·상태 판정에 사용 */
    List<Issue> findByProjectProjectIdAndStatusNot(Long projectId, String status);

    /** 사업의 이슈 전체 (해결 포함) — 이슈 레지스터 */
    List<Issue> findByProjectProjectId(Long projectId);

    long countByProjectProjectIdAndStatusNot(Long projectId, String status);
}
