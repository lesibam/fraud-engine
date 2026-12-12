package com.druzod.fraud.engine.adapter.out.persistence.repository;

import com.druzod.fraud.engine.adapter.out.persistence.entity.FraudFlagEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FraudFlagJpaRepository extends JpaRepository<FraudFlagEntity, UUID> {
    List<FraudFlagEntity> findByEvaluationIdOrderByCreatedAtAscIdAsc(UUID evaluationId);
}
