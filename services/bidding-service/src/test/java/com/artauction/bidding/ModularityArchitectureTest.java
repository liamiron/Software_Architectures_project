package com.artauction.bidding;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import java.util.Collection;
import java.util.Map;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * Automated architecture fitness functions for bidding-service (AGENTS.md guardrails 2 & 8):
 * enforces clean layering, zero cyclic dependencies, and no static in-memory state.
 */
class ModularityArchitectureTest {

    private static final JavaClasses PRODUCTION_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.artauction.bidding");

    @Test
    void domainLayerIsPureJavaWithNoOutboundDependencies() {
        noClasses().that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..application..",
                        "..api..",
                        "..infrastructure..",
                        "org.springframework..",
                        "jakarta.persistence..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void applicationLayerDoesNotDependOnApiOrInfrastructure() {
        noClasses().that().resideInAPackage("..application..")
                .should().dependOnClassesThat().resideInAnyPackage("..api..", "..infrastructure..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void apiLayerDoesNotDependOnInfrastructure() {
        noClasses().that().resideInAPackage("..api..")
                .should().dependOnClassesThat().resideInAPackage("..infrastructure..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void infrastructureLayerDoesNotDependOnApi() {
        noClasses().that().resideInAPackage("..infrastructure..")
                .should().dependOnClassesThat().resideInAPackage("..api..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void packagesHaveZeroCyclicDependencies() {
        slices().matching("com.artauction.bidding.(*)..")
                .should().beFreeOfCycles()
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void productionCodeHoldsNoStaticMutableCollectionsOrMaps() {
        fields().that().areStatic()
                .and().areDeclaredInClassesThat().resideInAPackage("com.artauction.bidding..")
                .should().notHaveRawType(Map.class)
                .andShould().notHaveRawType(Collection.class)
                .allowEmptyShould(true)
                .check(PRODUCTION_CLASSES);
    }
}
