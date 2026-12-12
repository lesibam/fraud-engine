package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.model.FraudFeatureVector;
import com.druzod.fraud.engine.domain.model.ModelScore;
import com.druzod.fraud.engine.domain.port.MlScorePort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/** Persists ML scores + feature snapshots next to their evaluation (same transaction as the evaluation save). */
@Repository
public class MlScorePersistenceAdapter implements MlScorePort {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    @Transactional
    public void persist(UUID evaluationId, ModelScore score, FraudFeatureVector features, AiConfigSnapshot configSnapshot) {
        entityManager.createNativeQuery("""
                        INSERT INTO ml_score
                            (evaluation_id, fraud_probability, model_version, feature_schema_version,
                             scoring_config_version, features, contributions)
                        VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb))
                        ON CONFLICT (evaluation_id) DO NOTHING
                        """)
                .setParameter(1, evaluationId)
                .setParameter(2, score.fraudProbability())
                .setParameter(3, score.modelVersion())
                .setParameter(4, score.featureSchemaVersion())
                .setParameter(5, configSnapshot.scoringConfigurationVersion())
                .setParameter(6, toJson(features.values()))
                .setParameter(7, toJson(score.contributions()))
                .executeUpdate();
    }

    private static String toJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (RuntimeException e) {
            throw new IllegalStateException("failed to serialise ML payload as JSON", e);
        }
    }
}
