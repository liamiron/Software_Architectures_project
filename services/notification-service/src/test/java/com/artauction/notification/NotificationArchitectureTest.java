package com.artauction.notification;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * Automated architecture fitness functions (AGENTS.md guardrail 8):
 * enforces hexagonal layering, zero cyclic dependencies, pure domain, and statelessness.
 */
class NotificationArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.artauction.notification");

    @Test
    void respectsHexagonalLayering() {
        layeredArchitecture()
                .consideringOnlyDependenciesInLayers()
                .layer("Domain").definedBy("com.artauction.notification.domain..")
                .layer("Application").definedBy("com.artauction.notification.application..")
                .layer("Infrastructure").definedBy("com.artauction.notification.infrastructure..")
                .layer("Api").definedBy("com.artauction.notification.api..")
                .whereLayer("Api").mayNotBeAccessedByAnyLayer()
                .whereLayer("Infrastructure").mayNotBeAccessedByAnyLayer()
                .whereLayer("Application").mayOnlyBeAccessedByLayers("Api", "Infrastructure")
                .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Infrastructure", "Api")
                .check(CLASSES);
    }

    @Test
    void domainHasZeroFrameworkDependencies() {
        noClasses()
                .that().resideInAPackage("com.artauction.notification.domain..")
                .should().dependOnClassesThat()
                .resideInAnyPackage(
                        "org.springframework..",
                        "jakarta.persistence..",
                        "org.hibernate..",
                        "tools.jackson..")
                .check(CLASSES);
    }

    @Test
    void hasZeroCyclicDependenciesBetweenPackages() {
        slices()
                .matching("com.artauction.notification.(*)..")
                .should().beFreeOfCycles()
                .check(CLASSES);
    }

    @Test
    void hasNoMutableStaticFields() {
        fields()
                .that().areDeclaredInClassesThat().resideInAPackage("com.artauction.notification..")
                .and().areStatic()
                .and().doNotHaveModifier(JavaModifier.SYNTHETIC)
                .should().beFinal()
                .check(CLASSES);
    }
}
