package com.example.projtrack.template.repository;

import com.example.projtrack.template.domain.TemplateItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TemplateItemRepository extends JpaRepository<TemplateItem, Long> {

    List<TemplateItem> findByTemplateIdOrderBySortOrderAscItemIdAsc(Long templateId);
}
