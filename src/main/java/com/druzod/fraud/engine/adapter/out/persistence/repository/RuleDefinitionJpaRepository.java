package com.druzod.fraud.engine.adapter.out.persistence.repository;

import com.druzod.fraud.engine.adapter.out.persistence.entity.RuleDefinitionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RuleDefinitionJpaRepository extends JpaRepository<RuleDefinitionEntity, String> {
    List<RuleDefinitionEntity> findAllByOrderByRuleIdAsc();
}
