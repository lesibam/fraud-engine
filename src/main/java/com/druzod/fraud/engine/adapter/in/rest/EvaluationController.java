package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.adapter.in.rest.dto.EvaluationResponse;
import com.druzod.fraud.engine.adapter.in.rest.dto.TransactionRequest;
import com.druzod.fraud.engine.application.dto.EvaluateTransactionCommand;
import com.druzod.fraud.engine.application.usecase.EvaluateTransactionUseCase;
import com.druzod.fraud.engine.application.usecase.GetEvaluationUseCase;
import com.druzod.fraud.engine.domain.model.CountryCode;
import com.druzod.fraud.engine.domain.model.CustomerId;
import com.druzod.fraud.engine.domain.model.MerchantId;
import com.druzod.fraud.engine.domain.model.Money;
import com.druzod.fraud.engine.domain.model.Transaction;
import com.druzod.fraud.engine.domain.model.TransactionId;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * POST /evaluations and GET /evaluations/{transactionId} (§8).
 *
 * <p>POST returns <b>200</b> with an {@link EvaluationResponse} (not 201): evaluation is
 * synchronous and may return ALREADY_PROCESSED for an idempotency-keyed transaction, in
 * which case the existing evaluation is returned when retrievable, otherwise an
 * ALREADY_PROCESSED response shell. Validation failures from DTO/domain constructors
 * (IllegalArgumentException) map to 400 via {@link ApiExceptionHandler}.
 *
 * <p>Transaction id generation: UUIDv7 (time-ordered) when absent, via uuid-creator;
 * the adapter is the acceptable place to generate ids.
 */
@RestController
@RequestMapping("/api/v1")
public class EvaluationController {

    private final EvaluateTransactionUseCase evaluateTransactionUseCase;
    private final GetEvaluationUseCase getEvaluationUseCase;

    public EvaluationController(EvaluateTransactionUseCase evaluateTransactionUseCase,
                                GetEvaluationUseCase getEvaluationUseCase) {
        this.evaluateTransactionUseCase = evaluateTransactionUseCase;
        this.getEvaluationUseCase = getEvaluationUseCase;
    }

    @PostMapping("/evaluations")
    public ResponseEntity<EvaluationResponse> evaluate(@Valid @RequestBody TransactionRequest request) {
        Transaction transaction = toDomain(request);
        var result = evaluateTransactionUseCase.handle(EvaluateTransactionCommand.sync(transaction));
        if (result.isAlreadyProcessed()) {
            return ResponseEntity.ok(getEvaluationUseCase.handle(transaction.id())
                    .map(evaluation -> EvaluationResponse.from(evaluation, "ALREADY_PROCESSED"))
                    .orElseGet(() -> EvaluationResponse.alreadyProcessed(
                            transaction.id().value().toString())));
        }
        return result.evaluation()
                .map(evaluation -> ResponseEntity.ok(EvaluationResponse.from(evaluation, "EVALUATED")))
                .orElseGet(() -> ResponseEntity.ok(EvaluationResponse.alreadyProcessed(
                        transaction.id().value().toString())));
    }

    @GetMapping("/evaluations/{transactionId}")
    public EvaluationResponse getEvaluation(@PathVariable String transactionId) {
        TransactionId id = TransactionId.of(transactionId);
        return getEvaluationUseCase.handle(id)
                .map(evaluation -> EvaluationResponse.from(evaluation, "EVALUATED"))
                .orElseThrow(() -> new NoSuchElementException(
                        "Evaluation not found for transactionId=" + transactionId));
    }

    static Transaction toDomain(TransactionRequest request) {
        TransactionId id = request.transactionId() == null || request.transactionId().isBlank()
                ? new TransactionId(com.github.f4b6a3.uuid.UuidCreator.getTimeOrderedEpoch())
                : TransactionId.of(request.transactionId());
        BigDecimal amount;
        try {
            amount = new BigDecimal(request.amount());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("amount must be a decimal value: " + request.amount(), ex);
        }
        return new Transaction(
                id,
                request.externalId(),
                new CustomerId(request.customerId()),
                new Money(amount, request.currency()),
                new MerchantId(request.merchantId()),
                request.merchantCategoryCode(),
                new CountryCode(request.country()),
                request.channel(),
                request.deviceId(),
                request.category(),
                request.occurredAt());
    }
}
