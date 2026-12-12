package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.adapter.in.rest.dto.ReplayRequest;
import com.druzod.fraud.engine.adapter.in.rest.dto.ReplayResultResponse;
import com.druzod.fraud.engine.application.usecase.ReplayEvaluationsUseCase;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /replay (§8). Returns <b>200</b> (not 202): replay runs synchronously in this
 * implementation and returns its counts. Actor is the SecurityContext name or "api".
 * {@code from > to} is rejected with 400 via IllegalArgumentException.
 */
@RestController
@RequestMapping("/api/v1")
public class ReplayController {

    private final ReplayEvaluationsUseCase replayEvaluationsUseCase;

    public ReplayController(ReplayEvaluationsUseCase replayEvaluationsUseCase) {
        this.replayEvaluationsUseCase = replayEvaluationsUseCase;
    }

    @PostMapping("/replay")
    public ReplayResultResponse replay(@Valid @RequestBody ReplayRequest request) {
        if (request.from().isAfter(request.to())) {
            throw new IllegalArgumentException("from must be before or equal to to");
        }
        boolean dryRun = request.dryRun() != null && request.dryRun();
        var result = replayEvaluationsUseCase.handle(request.from(), request.to(), dryRun, ActorResolver.actor());
        return ReplayResultResponse.from(result);
    }
}
