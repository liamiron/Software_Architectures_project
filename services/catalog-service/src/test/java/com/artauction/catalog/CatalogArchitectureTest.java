package com.artauction.catalog;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/** Automated architecture fitness functions for catalog-service (AGENTS.md guardrail 8). */
class CatalogArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.artauction.catalog");

    @Test
    void respectsHexagonalLayering() {
        layeredArchitecture()
                .consideringOnlyDependenciesInLayers()
                .layer("Domain").definedBy("com.artauction.catalog.domain..")
                .layer("Application").definedBy("com.artauction.catalog.application..")
                .layer("Infrastructure").definedBy("com.artauction.catalog.infrastructure..")
                .layer("Api").definedBy("com.artauction.catalog.api..")
                .whereLayer("Api").mayNotBeAccessedByAnyLayer()
                .whereLayer("Infrastructure").mayNotBeAccessedByAnyLayer()
                .whereLayer("Application").mayOnlyBeAccessedByLayers("Api", "Infrastructure")
                .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Infrastructure", "Api")
                .check(CLASSES);
    }

    @Test
    void domainHasZeroFrameworkDependencies() {
        noClasses()
                .that().resideInAPackage("com.artauction.catalog.domain..")
                .should().dependOnClassesThat()
                .resideInAnyPackage(
                        "org.springframework..",
                        "jakarta.persistence..",
                        "org.hibernate..",
                        "io.minio..",
                        "tools.jackson..")
                .check(CLASSES);
    }

    @Test
    void hasZeroCyclicDependenciesBetweenPackages() {
        slices()
                .matching("com.artauction.catalog.(*)..")
                .should().beFreeOfCycles()
                .check(CLASSES);
    }

    @Test
    void hasNoMutableStaticFields() {
        fields()
                .that().areDeclaredInClassesThat().resideInAPackage("com.artauction.catalog..")
                .and().areStatic()
                .and().doNotHaveModifier(JavaModifier.SYNTHETIC)
                .should().beFinal()
                .check(CLASSES);
    }
}
