package com.druzod.fraud.engine.adapter.out.ml;

import com.druzod.fraud.engine.domain.model.FraudFeatureVector;
import com.druzod.fraud.engine.domain.model.ModelScore;
import com.druzod.fraud.engine.domain.port.ModelScorerPort;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * ONNX Runtime adapter for the Stage 4 GBM scorer. The model artifact is trained offline
 * (tools/ml pipeline, Stage 3) and loaded at startup when configured — never downloaded or
 * initialized during evaluation. With no model configured (the default) every call returns
 * empty: ML is simply unavailable and the engine fails open per its snapshot policy.
 *
 * <p>Feature contributions/SHAP are not produced by the ONNX runtime (TreeExplainer lives in
 * the training pipeline); contributions are therefore empty in this version — the probability
 * and versions are still persisted for shadow-mode evaluation.
 */
@Component
public class OnnxModelScorer implements ModelScorerPort {

    private static final Logger log = LoggerFactory.getLogger(OnnxModelScorer.class);

    private final String modelPath;
    private final String configuredVersion;
    private final long timeoutMs;

    private ortSessionHolder holder;
    private ExecutorService executor;

    public OnnxModelScorer(@Value("${fraud.ai.ml.model-path:}") String modelPath,
                           @Value("${fraud.ai.ml.model-version:none}") String configuredVersion,
                           @Value("${fraud.ai.ml.timeout-ms:10}") long timeoutMs) {
        this.modelPath = modelPath == null ? "" : modelPath;
        this.configuredVersion = configuredVersion == null ? "none" : configuredVersion;
        this.timeoutMs = timeoutMs < 1 ? 10 : timeoutMs;
    }

    // Holder indirection keeps ONNX types out of the hot signature surface for tests.
    private record ortSessionHolder(ai.onnxruntime.OrtEnvironment env,
                                    ai.onnxruntime.OrtSession session,
                                    String inputName) {
    }

    @PostConstruct
    void loadModelAtStartup() {
        if (modelPath.isBlank() || "none".equals(configuredVersion)) {
            log.info("ONNX model not configured (fraud.ai.ml.model-path/version) — ML scoring unavailable, engine fail-open");
            return;
        }
        try {
            if (!Files.exists(Path.of(modelPath))) {
                log.warn("ONNX model path {} does not exist — ML scoring unavailable", modelPath);
                return;
            }
            var env = ai.onnxruntime.OrtEnvironment.getEnvironment();
            var session = env.createSession(modelPath, new ai.onnxruntime.OrtSession.SessionOptions());
            String inputName = session.getInputInfo().keySet().stream().findFirst().orElse("input");
            this.holder = new ortSessionHolder(env, session, inputName);
            this.executor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "onnx-scorer");
                t.setDaemon(true);
                return t;
            });
            log.info("ONNX model loaded: version={} path={} input={}", configuredVersion, modelPath, inputName);
        } catch (Exception e) {
            log.warn("failed to load ONNX model {} ({}): {} — ML scoring unavailable", modelPath, configuredVersion, e.toString());
            this.holder = null;
        }
    }

    @PreDestroy
    void closeModel() {
        try {
            if (holder != null) holder.session().close();
            if (holder != null) holder.env().close();
        } catch (Exception ignored) {
            // shutdown best-effort
        }
        if (executor != null) executor.shutdownNow();
    }

    @Override
    public Optional<ModelScore> score(FraudFeatureVector features, String modelVersion) {
        var current = holder;
        if (current == null || executor == null) {
            return Optional.empty();
        }
        if (modelVersion == null || !modelVersion.equals(configuredVersion)) {
            log.debug("requested model version {} != configured {}; refusing", modelVersion, configuredVersion);
            return Optional.empty();
        }
        if (!FraudFeatureVector.SCHEMA_V1.equals(features.schemaVersion())) {
            log.debug("incompatible feature schema {} (expected {})", features.schemaVersion(), FraudFeatureVector.SCHEMA_V1);
            return Optional.empty();
        }
        float[][] input = toInput(features);
        try {
            var future = executor.submit(() -> runOnce(current, input));
            Double probability = future.get(timeoutMs, TimeUnit.MILLISECONDS);
            return probability == null ? Optional.empty()
                    : Optional.of(new ModelScore(probability, configuredVersion, features.schemaVersion(), Map.of()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            log.debug("ONNX inference failed: {}", e.toString());
            return Optional.empty();
        }
    }

    private Double runOnce(ortSessionHolder current, float[][] input) throws Exception {
        try (var tensor = ai.onnxruntime.OnnxTensor.createTensor(current.env(), FloatBuffer.wrap(flatten(input)), new long[]{1, input[0].length})) {
            try (var result = current.session().run(Map.of(current.inputName(), tensor))) {
                for (var output : result) {
                    Object value = output.getValue();
                    Double p = asProbability(value);
                    if (p != null) return p;
                }
                return null;
            }
        }
    }

    private static float[] flatten(float[][] input) {
        return input[0].clone();
    }

    private static Double asProbability(Object value) {
        if (value instanceof float[][] arr && arr.length > 0 && arr[0].length >= 1) {
            float[] row = arr[0];
            return row.length >= 2 ? (double) row[1] : (double) row[0];
        }
        if (value instanceof float[] arr && arr.length >= 1) {
            return arr.length >= 2 ? (double) arr[1] : (double) arr[0];
        }
        return null;
    }

    static float[][] toInput(FraudFeatureVector features) {
        float[][] input = new float[1][FraudFeatureVector.FEATURE_NAMES_V1.size()];
        for (int i = 0; i < FraudFeatureVector.FEATURE_NAMES_V1.size(); i++) {
            Double v = features.values().get(FraudFeatureVector.FEATURE_NAMES_V1.get(i));
            input[0][i] = v == null ? Float.NaN : v.floatValue();
        }
        return input;
    }
}
