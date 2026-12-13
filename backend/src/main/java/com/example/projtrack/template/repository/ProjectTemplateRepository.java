package com.example.projtrack.template.repository;

import com.example.projtrack.template.domain.ProjectTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProjectTemplateRepository extends JpaRepository<ProjectTemplate, Long> {

    List<ProjectTemplate> findAllByOrderByProjectTypeAscNameAsc();
}
