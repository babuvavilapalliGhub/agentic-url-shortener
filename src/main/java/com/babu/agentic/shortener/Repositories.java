package com.babu.agentic.shortener;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

interface UrlMappingRepository extends JpaRepository<UrlMapping, Long> {
  Optional<UrlMapping> findByCode(String code);

  boolean existsByCode(String code);
}

interface ClickEventRepository extends JpaRepository<ClickEvent, Long> {
  List<ClickEvent> findByCodeOrderByClickedAtAsc(String code);

  long countByCode(String code);
}
