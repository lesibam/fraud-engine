package com.druzod.fraud.engine;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Enforces the §3.1 layering constraints. The domain.rules subpackage is plain (no Spring
 * either — see ADR 0005), so the domain rule is asserted without exceptions.
 */
class ArchitectureTest {

    private static final String BASE = "com.druzod.fraud.engine";

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(BASE);
    }

    @Test
    void domainDependsOnNothingOutsideJavaAndDomain() {
        noClasses().that().resideInAPackage(BASE + ".domain..")
                .should().dependOnClassesThat().resideOutsideOfPackages("java..", BASE + ".domain..")
                .because("domain is pure Java (guide §3.1): no Spring, Jakarta, Jackson or SLF4J")
                .check(classes);
    }

    @Test
    void applicationDependsOnlyOnDomainAndJava() {
        noClasses().that().resideInAPackage(BASE + ".application..")
                .should().dependOnClassesThat().resideOutsideOfPackages("java..", BASE + ".domain..", BASE + ".application..")
                .because("application is orchestration only, framework-free (guide §3.1)")
                .check(classes);
    }

    @Test
    void adaptersDoNotDependOnEachOther() {
        noClasses().that().resideInAPackage(BASE + ".adapter.in..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".adapter.out..")
                .because("adapter.in must not import adapter.out (guide §3.1)")
                .check(classes);
        noClasses().that().resideInAPackage(BASE + ".adapter.out..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".adapter.in..")
                .because("adapter.out must not import adapter.in (guide §3.1)")
                .check(classes);
    }

    @Test
    void onlyConfigDefinesConfigurationAndBeans() {
        noClasses().that().resideOutsideOfPackage(BASE + ".config..")
                .should().beAnnotatedWith(org.springframework.context.annotation.Configuration.class)
                .because("only config may use @Configuration (guide §3.1)")
                .check(classes);
    }

    @Test
    void nothingDependsOnConfig() {
        noClasses().that().resideOutsideOfPackage(BASE + ".config..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".config..")
                .because("config is the wiring root; nothing imports it (guide §3.1)")
                .check(classes);
    }
}
