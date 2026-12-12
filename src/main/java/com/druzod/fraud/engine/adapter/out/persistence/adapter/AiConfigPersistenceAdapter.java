package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.domain.model.AiConfigSnapshot;
import com.druzod.fraud.engine.domain.model.MlMode;
import com.druzod.fraud.engine.domain.port.AiConfigPort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Append-only versioned AI configuration store; latest config_version wins. Rollback = save a new row with prior values. */
@Repository
public class AiConfigPersistenceAdapter implements AiConfigPort {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public AiConfigSnapshot loadLatest() {
        var rows = entityManager.createNativeQuery("""
                        SELECT ml_enabled, ml_mode, analyst_enabled, anomaly_enabled, model_version,
                               feature_schema_version, config_version, minimum_confidence,
                               review_band_only, fail_open
                        FROM ai_runtime_config ORDER BY config_version DESC LIMIT 1
                        """).getResultList();
        if (rows.isEmpty()) {
            return AiConfigSnapshot.off();
        }
        Object[] r = (Object[]) rows.get(0);
        return new AiConfigSnapshot(
                (Boolean) r[0],
                MlMode.valueOf((String) r[1]),
                (Boolean) r[2],
                (Boolean) r[3],
                (String) r[4],
                (String) r[5],
                ((Number) r[6]).intValue(),
                ((Number) r[7]).doubleValue(),
                (Boolean) r[8],
                (Boolean) r[9]);
    }

    @Override
    @Transactional
    public AiConfigSnapshot save(AiConfigSnapshot next, String actor) {
        entityManager.createNativeQuery("""
                        INSERT INTO ai_runtime_config
                            (config_version, ml_enabled, ml_mode, analyst_enabled, anomaly_enabled,
                             model_version, feature_schema_version, minimum_confidence,
                             review_band_only, fail_open, updated_by)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """)
                .setParameter(1, next.scoringConfigurationVersion())
                .setParameter(2, next.mlEnabled())
                .setParameter(3, next.mlMode().name())
                .setParameter(4, next.analystEnabled())
                .setParameter(5, next.anomalyEnabled())
                .setParameter(6, next.modelVersion())
                .setParameter(7, next.featureSchemaVersion())
                .setParameter(8, next.minimumConfidence())
                .setParameter(9, next.reviewBandOnly())
                .setParameter(10, next.failOpen())
                .setParameter(11, actor)
                .executeUpdate();
        return next;
    }
}
