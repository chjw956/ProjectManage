package com.example.projtrack.auth.repository;

import com.example.projtrack.auth.domain.AppUserAffiliation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AppUserAffiliationRepository extends JpaRepository<AppUserAffiliation, Long> {

    List<AppUserAffiliation> findByUserIdOrderByEmpNo(Long userId);

    List<AppUserAffiliation> findByUserIdIn(Collection<Long> userIds);

    List<AppUserAffiliation> findByEmpNoIn(Collection<String> empNos);

    Optional<AppUserAffiliation> findByEmpNo(String empNo);
}
