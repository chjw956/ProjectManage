package com.example.projtrack.gov.repository;

import com.example.projtrack.gov.domain.BudgetLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BudgetLineRepository extends JpaRepository<BudgetLine, Long> {
    List<BudgetLine> findByGrantIdOrderByLineIdAsc(Long grantId);
}
