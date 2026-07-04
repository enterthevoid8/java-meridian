package com.meridian;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Architecture-as-code: the hexagonal boundaries are TESTED, not documented.
 * A PR that imports Spring into the domain, or reaches from the domain into
 * an adapter, fails CI — the architecture cannot silently rot.
 *
 * <p>One documented exception (see docs/DECISIONS.md, ADR-004): the domain may
 * use Jackson <em>annotations</em> on events. They are inert metadata that pin
 * stable wire names; the alternative (external mixins) buys purity at the cost
 * of a second registry that must be kept in sync with the sealed hierarchy.</p>
 */
@AnalyzeClasses(packages = "com.meridian", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domain_is_framework_free =
            classes().that().resideInAPackage("..domain..")
                    .should().onlyDependOnClassesThat()
                    .resideInAnyPackage(
                            "java..",
                            "com.meridian.domain..",
                            "com.fasterxml.jackson.annotation..") // ADR-004: inert metadata only
                    .because("the domain must run (and be tested) without any framework on the classpath");

    @ArchTest
    static final ArchRule domain_never_reaches_outward =
            noClasses().that().resideInAPackage("..domain..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("..application..", "..adapters..", "..config..", "..observability..")
                    .because("dependencies point INWARD: adapters know the domain, never the reverse");

    @ArchTest
    static final ArchRule jpa_stays_in_persistence_adapters =
            noClasses().that().resideOutsideOfPackage("..adapters.out.persistence..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("jakarta.persistence..")
                    .because("entity mapping is an adapter concern; leaking JPA couples everything to the database");

    @ArchTest
    static final ArchRule controllers_never_touch_repositories_directly =
            noClasses().that().resideInAPackage("..adapters.in.rest..")
                    .should().dependOnClassesThat()
                    .haveSimpleNameEndingWith("Repository")
                    .because("the REST edge goes through application services and ports, not straight to the database");

    @ArchTest
    static final ArchRule kafka_is_quarantined_to_its_adapter =
            noClasses().that().resideOutsideOfPackage("..adapters.out.messaging..")
                    .and().resideOutsideOfPackage("..config..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("org.springframework.kafka..", "org.apache.kafka..")
                    .because("swapping the message broker must touch exactly one package");
}
