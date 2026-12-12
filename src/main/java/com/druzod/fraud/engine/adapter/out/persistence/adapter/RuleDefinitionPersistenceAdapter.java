package com.druzod.fraud.engine.adapter.out.persistence.adapter;

import com.druzod.fraud.engine.adapter.out.persistence.entity.RuleDefinitionAuditEntity;
import com.druzod.fraud.engine.adapter.out.persistence.mapper.PersistenceMapper;
import com.druzod.fraud.engine.adapter.out.persistence.repository.RuleDefinitionAuditJpaRepository;
import com.druzod.fraud.engine.adapter.out.persistence.repository.RuleDefinitionJpaRepository;
import com.druzod.fraud.engine.domain.port.RuleDefinitionPort;
import com.druzod.fraud.engine.domain.rule.RuleDefinition;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleMode;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/** {@link RuleDefinitionPort} backed by Postgres. Updates write the definition row and a
 *  {@code rule_definition_audit} row (old/new params JSONB) in one transaction. */
@Repository
public class RuleDefinitionPersistenceAdapter implements RuleDefinitionPort {

    private final RuleDefinitionJpaRepository repository;
    private final RuleDefinitionAuditJpaRepository auditRepository;

    public RuleDefinitionPersistenceAdapter(RuleDefinitionJpaRepository repository,
                                            RuleDefinitionAuditJpaRepository auditRepository) {
        this.repository = repository;
        this.auditRepository = auditRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<RuleDefinition> loadAll() {
        return repository.findAllByOrderByRuleIdAsc().stream().map(PersistenceMapper::toDomain).toList();
    }

    /**
     * Updates enabled/mode/params of an existing rule and inserts an audit row capturing the
     * old and new params. A {@code null} params argument leaves existing params unchanged.
     *
     * @throws NoSuchElementException if no definition exists for {@code ruleId} (REST maps to 404)
     */
    @Override
    @Transactional
    public RuleDefinition update(RuleId ruleId, boolean enabled, RuleMode mode, Map<String, Object> params, String actor) {
        var entity = repository.findById(ruleId.value())
                .orElseThrow(() -> new NoSuchElementException("Rule definition not found: " + ruleId.value()));

        Map<String, Object> oldParams = new LinkedHashMap<>(PersistenceMapper.copy(entity.getParams()));
        Map<String, Object> newParams = params == null ? oldParams : new LinkedHashMap<>(params);

        entity.setEnabled(enabled);
        entity.setMode(mode);
        entity.setParams(newParams);
        var now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        entity.setUpdatedAt(now);
        entity.setUpdatedBy(actor);
        var saved = repository.saveAndFlush(entity);

        auditRepository.save(new RuleDefinitionAuditEntity(ruleId.value(), oldParams, newParams, now, actor));

        return PersistenceMapper.toDomain(saved);
    }
}
