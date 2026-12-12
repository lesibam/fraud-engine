package com.druzod.fraud.engine.adapter.out.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** JPA entity for {@code rule_definition_audit} (V1). Never leaves the persistence package. */
@Entity
@Table(name = "rule_definition_audit")
public class RuleDefinitionAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "rule_id", nullable = false, length = 64)
    private String ruleId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "old_value", columnDefinition = "jsonb")
    private Map<String, Object> oldValue;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "new_value", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> newValue = new LinkedHashMap<>();

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    @Column(name = "changed_by", nullable = false, length = 128)
    private String changedBy;

    protected RuleDefinitionAuditEntity() {
    }

    public RuleDefinitionAuditEntity(String ruleId, Map<String, Object> oldValue, Map<String, Object> newValue,
                                     Instant changedAt, String changedBy) {
        this.ruleId = ruleId;
        this.oldValue = oldValue == null ? null : new LinkedHashMap<>(oldValue);
        this.newValue = newValue == null ? new LinkedHashMap<>() : new LinkedHashMap<>(newValue);
        this.changedAt = changedAt;
        this.changedBy = changedBy;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRuleId() { return ruleId; }
    public void setRuleId(String ruleId) { this.ruleId = ruleId; }
    public Map<String, Object> getOldValue() { return oldValue; }
    public void setOldValue(Map<String, Object> oldValue) {
        this.oldValue = oldValue == null ? null : new LinkedHashMap<>(oldValue);
    }
    public Map<String, Object> getNewValue() { return newValue; }
    public void setNewValue(Map<String, Object> newValue) {
        this.newValue = newValue == null ? new LinkedHashMap<>() : new LinkedHashMap<>(newValue);
    }
    public Instant getChangedAt() { return changedAt; }
    public void setChangedAt(Instant changedAt) { this.changedAt = changedAt; }
    public String getChangedBy() { return changedBy; }
    public void setChangedBy(String changedBy) { this.changedBy = changedBy; }
}
