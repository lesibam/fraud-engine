package com.druzod.fraud.engine.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Deployment defaults for fraud.ai (guide §3). The DB-backed AiConfigPort store is the
 * runtime source of truth once a row exists (precedence: runtime store > this config > OFF);
 * these values seed the initial snapshot only.
 */
@ConfigurationProperties(prefix = "fraud.ai")
public record FraudAiProperties(
        boolean enabled,
        Ml ml,
        Analyst analyst,
        OutcomeCapture outcomeCapture,
        Recommendations recommendations
) {
    public FraudAiProperties {
        if (ml == null) ml = Ml.defaults();
        if (analyst == null) analyst = Analyst.defaults();
        if (outcomeCapture == null) outcomeCapture = new OutcomeCapture(true);
        if (recommendations == null) recommendations = new Recommendations(false);
    }

    public record Ml(
            boolean enabled,
            String mode,
            String modelProvider,
            String modelVersion,
            String modelPath,
            int timeoutMs,
            Scoring scoring,
            Anomaly anomaly
    ) {
        public static Ml defaults() {
            return new Ml(false, "OFF", "ONNX", "none", "", 10,
                    new Scoring(0.70, true, true), new Anomaly(false));
        }

        public Ml {
            if (mode == null || mode.isBlank()) mode = "OFF";
            if (modelProvider == null || modelProvider.isBlank()) modelProvider = "ONNX";
            if (modelVersion == null || modelVersion.isBlank()) modelVersion = "none";
            if (modelPath == null) modelPath = "";
            if (timeoutMs < 1) timeoutMs = 10;
            if (scoring == null) scoring = new Scoring(0.70, true, true);
            if (anomaly == null) anomaly = new Anomaly(false);
        }
    }

    public record Scoring(double minimumConfidence, boolean reviewBandOnly, boolean failOpen) {
    }

    public record Anomaly(boolean enabled) {
    }

    public record Analyst(
            boolean enabled,
            String provider,
            String model,
            double temperature,
            int maxTokens
    ) {
        public static Analyst defaults() {
            return new Analyst(false, "OPENAI", "", 0.1, 1500);
        }

        public Analyst {
            if (provider == null || provider.isBlank()) provider = "OPENAI";
            if (model == null) model = "";
        }
    }

    public record OutcomeCapture(boolean enabled) {
    }

    public record Recommendations(boolean enabled) {
    }
}
