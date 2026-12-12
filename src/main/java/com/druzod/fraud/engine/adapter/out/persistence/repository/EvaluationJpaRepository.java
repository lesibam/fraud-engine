package com.druzod.fraud.engine.adapter.out.persistence.repository;

import com.druzod.fraud.engine.adapter.out.persistence.entity.EvaluationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface EvaluationJpaRepository extends JpaRepository<EvaluationEntity, UUID> {
    Optional<EvaluationEntity> findTopByTransactionIdOrderByEvaluatedAtDesc(UUID transactionId);
    boolean existsByTransactionIdAndRulesetVersion(UUID transactionId, String rulesetVersion);
}
