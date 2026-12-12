package com.druzod.fraud.engine.adapter.in.rest;

import com.druzod.fraud.engine.adapter.in.rest.dto.AiConfigResponse;
import com.druzod.fraud.engine.adapter.in.rest.dto.AiConfigUpdateRequest;
import com.druzod.fraud.engine.application.dto.AiConfigUpdateCommand;
import com.druzod.fraud.engine.application.usecase.ManageAiConfigUseCase;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Runtime AI configuration (Stage 3.3): versioned, persisted, audited; rollback = PUT the previous snapshot's values. */
@RestController
@RequestMapping("/api/v1/admin/ai-config")
public class AiAdminController {

    private final ManageAiConfigUseCase manageAiConfigUseCase;

    public AiAdminController(ManageAiConfigUseCase manageAiConfigUseCase) {
        this.manageAiConfigUseCase = manageAiConfigUseCase;
    }

    @GetMapping
    public AiConfigResponse get() {
        return AiConfigResponse.from(manageAiConfigUseCase.get());
    }

    @PutMapping
    public AiConfigResponse update(@Valid @RequestBody AiConfigUpdateRequest request) {
        var updated = manageAiConfigUseCase.update(new AiConfigUpdateCommand(
                request.mlEnabled(), request.mlMode(), request.analystEnabled(), request.anomalyEnabled(),
                request.modelVersion(), request.minimumConfidence(), request.reviewBandOnly(),
                request.failOpen(), ActorResolver.actor()));
        return AiConfigResponse.from(updated);
    }
}
