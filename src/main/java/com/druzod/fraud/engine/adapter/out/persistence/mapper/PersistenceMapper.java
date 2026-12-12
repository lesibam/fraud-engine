package com.druzod.fraud.engine.adapter.out.persistence.mapper;

import com.druzod.fraud.engine.adapter.out.persistence.entity.EvaluationEntity;
import com.druzod.fraud.engine.adapter.out.persistence.entity.FraudFlagEntity;
import com.druzod.fraud.engine.adapter.out.persistence.entity.RuleDefinitionEntity;
import com.druzod.fraud.engine.adapter.out.persistence.entity.RuleErrorEntity;
import com.druzod.fraud.engine.adapter.out.persistence.entity.TransactionEntity;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.Evaluation;
import com.druzod.fraud.engine.domain.model.EvaluationId;
import com.druzod.fraud.engine.domain.model.FraudFlag;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.RulesetVersion;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionId;
import com.druzod.fraud.engine.domain.rule.RuleDefinition;
import com.druzod.fraud.engine.domain.rule.RuleId;
import com.druzod.fraud.engine.domain.rule.RuleOutcome;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Converts between JPA entities (persistence package only) and frozen domain records. */
public final class PersistenceMapper {

    private PersistenceMapper() {
    }

    public static Transaction toDomain(TransactionEntity e) {
        return new Transaction(
                new TransactionId(e.getId()),
                e.getExternalId(),
                new CustomerId(e.getCustomerId()),
                new Money(e.getAmount(), e.getCurrency()),
                new MerchantId(e.getMerchantId()),
                e.getMerchantCategoryCode(),
                new CountryCode(e.getCountry()),
                e.getChannel(),
                e.getDeviceId(),
                e.getCategory(),
                e.getOccurredAt());
    }

    /** Entity carrying transaction fields; {@code ingested_at} is DB-defaulted on native insert. */
    public static TransactionEntity toEntity(Transaction t) {
        return new TransactionEntity(t.id().value(), t.externalId(), t.customerId().value(),
                t.amount().amount(), t.amount().currency(), t.merchantId().value(), t.merchantCategoryCode(),
                t.country().value(), t.channel(), t.deviceId(), t.category(), t.occurredAt());
    }

    public static Evaluation toDomain(EvaluationEntity e, List<FraudFlagEntity> flags, List<RuleErrorEntity> errors) {
        var domainFlags = flags.stream().map(PersistenceMapper::toDomain).toList();
        var domainErrors = errors.stream()
                .map(x -> new RuleOutcome.Errored(new RuleId(x.getRuleId()), x.getRuleVersion(), x.getMessage()))
                .toList();
        return new Evaluation(
                new EvaluationId(e.getId()),
                new TransactionId(e.getTransactionId()),
                new CustomerId(e.getCustomerId()),
                new RulesetVersion(e.getRulesetVersion()),
                e.getDecision(),
                e.getTotalScore(),
                domainFlags,
                domainErrors,
                e.getEvaluatedAt(),
                e.getDurationMillis());
    }

    public static FraudFlag toDomain(FraudFlagEntity e) {
        return new FraudFlag(
                new RuleId(e.getRuleId()), e.getRuleVersion(), e.getSeverity(), e.getScore(),
                e.getReason(), copy(e.getEvidence()), e.isShadow());
    }

    public static RuleDefinition toDomain(RuleDefinitionEntity e) {
        return new RuleDefinition(
                new RuleId(e.getRuleId()), e.getVersion(), e.isEnabled(), e.getMode(),
                copy(e.getParams()), e.getUpdatedAt(), e.getUpdatedBy());
    }

    public static Map<String, Object> copy(Map<String, Object> in) {
        return in == null ? Map.of() : new LinkedHashMap<>(in);
    }
}
