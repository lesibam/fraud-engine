package com.druzod.fraud.engine.config;

import com.druzod.fraud.engine.application.engine.DeclarativeRule;
import com.druzod.fraud.engine.application.engine.DeclarativeRuleSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.beans.factory.support.GenericBeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Loads declarative (YAML) rules from {@code classpath:declarative-rules.yaml}
 * ({@code fraud.rules.declarative-location} to override) and registers one
 * {@link DeclarativeRule} bean per spec via a BeanDefinitionRegistryPostProcessor,
 * so the existing {@code List<FraudRule>} discovery in RuleRegistryImpl picks them
 * up unchanged.
 *
 * <p>YAML rules are additive: code rules keep their beans and a YAML id colliding
 * with a code rule (or another YAML rule) fails startup — silently shadowing a rule
 * would be a correctness hazard. YAML rules still need a {@code rule_definition}
 * row (seeded disabled/SHADOW) before they can fire; enabling, mode and parameter
 * overrides then work through the existing admin API with no redeploy. If the YAML
 * file is absent, nothing registers and the engine behaves exactly as before.</p>
 */
@Configuration
public class DeclarativeRulesConfig {

    private static final Logger log = LoggerFactory.getLogger(DeclarativeRulesConfig.class);

    /** Code-rule ids that YAML rules must not shadow. */
    static final Set<String> CODE_RULE_IDS = Set.of(
            "amount-threshold", "velocity-count", "velocity-amount", "impossible-travel",
            "spending-spike", "new-merchant-high-value", "blocklist", "structuring");

    @Bean
    static BeanDefinitionRegistryPostProcessor declarativeRuleBeans(Environment environment) {
        var location = environment.getProperty(
                "fraud.rules.declarative-location", "classpath:declarative-rules.yaml");
        return new BeanDefinitionRegistryPostProcessor() {
            @Override
            public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) {
                var resource = resolve(location);
                List<DeclarativeRuleSpec> specs;
                try {
                    specs = loadSpecs(resource);
                } catch (RuntimeException e) {
                    throw new IllegalStateException("failed to load declarative rules from " + location, e);
                }
                if (specs.isEmpty()) {
                    log.info("no declarative rules loaded from {}", location);
                    return;
                }
                for (var spec : specs) {
                    var definition = new GenericBeanDefinition();
                    definition.setBeanClass(DeclarativeRule.class);
                    Supplier<DeclarativeRule> supplier = () -> new DeclarativeRule(spec);
                    definition.setInstanceSupplier(supplier);
                    registry.registerBeanDefinition("declarativeRule-" + spec.id(), definition);
                    log.info("registered declarative rule '{}' (severity={}, score={}, signals={})",
                            spec.id(), spec.severity(), spec.score(), spec.signals());
                }
            }
        };
    }

    private static Resource resolve(String location) {
        var path = location.startsWith("classpath:") ? location.substring("classpath:".length()) : location;
        return new ClassPathResource(path);
    }

    /** Parses the YAML file (top-level {@code rules:} list) into validated specs. Visible for tests. */
    static List<DeclarativeRuleSpec> loadSpecs(Resource resource) {
        if (!resource.exists()) {
            return List.of();
        }
        Object loaded;
        try (InputStream in = resource.getInputStream()) {
            loaded = new Yaml().load(in);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read declarative rules from " + resource.getDescription(), e);
        }
        if (loaded == null) {
            return List.of();
        }
        if (!(loaded instanceof Map<?, ?> root) || !(root.get("rules") instanceof List<?> list)) {
            throw new IllegalStateException(
                    "declarative rules file must be a mapping with a top-level 'rules' list: " + resource.getDescription());
        }
        var specs = new ArrayList<DeclarativeRuleSpec>();
        var seen = new java.util.HashSet<String>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> raw)) {
                throw new IllegalStateException("each entry under 'rules' must be a mapping, got: " + item);
            }
            @SuppressWarnings("unchecked")
            var map = (Map<String, Object>) raw;
            DeclarativeRuleSpec spec;
            try {
                spec = DeclarativeRuleSpec.fromMap(new LinkedHashMap<>(map));
            } catch (RuntimeException e) {
                throw new IllegalStateException("invalid declarative rule in "
                        + resource.getDescription() + ": " + e.getMessage(), e);
            }
            if (CODE_RULE_IDS.contains(spec.id())) {
                throw new IllegalStateException("declarative rule id '" + spec.id()
                        + "' collides with a code rule — YAML rules must use new ids");
            }
            if (!seen.add(spec.id())) {
                throw new IllegalStateException("duplicate declarative rule id '" + spec.id() + "'");
            }
            specs.add(spec);
        }
        return specs;
    }
}
