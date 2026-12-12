package com.druzod.fraud.engine.adapter.out.persistence.entity;

import com.druzod.fraud.engine.domain.model.Decision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** JPA entity for {@code evaluation} (V1). Never leaves the persistence package. */
@Entity
@Table(name = "evaluation")
public class EvaluationEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "transaction_id", nullable = false)
    private UUID transactionId;

    @Column(name = "customer_id", nullable = false, length = 64)
    private String customerId;

    @Column(name = "ruleset_version", nullable = false, length = 32)
    private String rulesetVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 16)
    private Decision decision;

    @Column(name = "total_score", nullable = false, columnDefinition = "smallint")
    private short totalScore;

    @Column(name = "duration_millis", nullable = false)
    private int durationMillis;

    @Column(name = "evaluated_at", nullable = false)
    private Instant evaluatedAt;

    protected EvaluationEntity() {
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getTransactionId() { return transactionId; }
    public void setTransactionId(UUID transactionId) { this.transactionId = transactionId; }
    public String getCustomerId() { return customerId; }
    public void setCustomerId(String customerId) { this.customerId = customerId; }
    public String getRulesetVersion() { return rulesetVersion; }
    public void setRulesetVersion(String rulesetVersion) { this.rulesetVersion = rulesetVersion; }
    public Decision getDecision() { return decision; }
    public void setDecision(Decision decision) { this.decision = decision; }
    public short getTotalScore() { return totalScore; }
    public void setTotalScore(short totalScore) { this.totalScore = totalScore; }
    public int getDurationMillis() { return durationMillis; }
    public void setDurationMillis(int durationMillis) { this.durationMillis = durationMillis; }
    public Instant getEvaluatedAt() { return evaluatedAt; }
    public void setEvaluatedAt(Instant evaluatedAt) { this.evaluatedAt = evaluatedAt; }
}
