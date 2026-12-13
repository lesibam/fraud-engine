package com.druzod.fraud.engine.adapter.in.rest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Service-catalogue document (observability/integration plan §4D): a stable,
 * machine-readable landing page at {@code GET /api/v1} listing contract links and
 * operational endpoints for bank-wide discovery/harvesting. Version comes from
 * build info when present, else the configured app version.
 */
@RestController
@RequestMapping("/api/v1")
public class ServiceInfoController {

    private final String version;

    public ServiceInfoController(
            @Value("${info.app.version:${spring.application.version:unknown}}") String version) {
        this.version = version == null || version.isBlank() ? "unknown" : version;
    }

    @GetMapping
    public Map<String, Object> info() {
        var doc = new LinkedHashMap<String, Object>();
        doc.put("service", "fraud-engine");
        doc.put("version", version);
        doc.put("apiVersion", "v1");
        doc.put("description", "Fraud rule engine: Kafka ingestion, versioned rules, explainable flags");
        doc.put("contracts", Map.of(
                "openapi", "contracts/openapi.yaml",
                "asyncapi", "contracts/asyncapi.yaml",
                "integrationGuide", "docs/INTEGRATION_GUIDE.md"));
        doc.put("operational", Map.of(
                "health", "/actuator/health",
                "info", "/actuator/info",
                "metrics", "/actuator/prometheus"));
        doc.put("topics", Map.of(
                "inbound", "fraud.transactions.categorized.v1",
                "outbound", "fraud.flags.raised.v1",
                "dlt", "fraud.transactions.categorized.v1.dlt"));
        return doc;
    }
}
