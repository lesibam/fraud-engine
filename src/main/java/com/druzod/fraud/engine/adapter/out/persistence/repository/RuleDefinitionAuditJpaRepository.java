package com.druzod.fraud.engine.adapter.out.persistence.repository;

import com.druzod.fraud.engine.adapter.out.persistence.entity.RuleDefinitionAuditEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RuleDefinitionAuditJpaRepository extends JpaRepository<RuleDefinitionAuditEntity, Long> {
    List<RuleDefinitionAuditEntity> findByRuleIdOrderByIdAsc(String ruleId);
}
