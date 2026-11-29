package com.example.projtrack.auth.repository;

import com.example.projtrack.auth.domain.Dept;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeptRepository extends JpaRepository<Dept, String> {
}
