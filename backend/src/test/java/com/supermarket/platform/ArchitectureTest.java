package com.supermarket.platform;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Keeps the modular monolith modular. See docs/architecture.md. */
@AnalyzeClasses(packages = "com.supermarket.platform", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule modulesHaveNoCycles =
            slices().matching("com.supermarket.platform.(*)..").should().beFreeOfCycles();

    @ArchTest
    static final ArchRule domainKnowsNothingAboveIt = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage("..application..", "..api..", "..config..");

    @ArchTest
    static final ArchRule applicationDoesNotKnowTheWebLayer = noClasses().that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage("..api..", "org.springframework.web.bind..");

    @ArchTest
    static final ArchRule controllersDoNotTouchRepositories = noClasses().that().resideInAPackage("..api..")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository");

    @ArchTest
    static final ArchRule commonStandsAlone = noClasses().that().resideInAPackage("com.supermarket.platform.common..")
            .should().dependOnClassesThat(resideInAPackage("com.supermarket.platform..")
                    .and(not(resideInAPackage("com.supermarket.platform.common.."))));
}
