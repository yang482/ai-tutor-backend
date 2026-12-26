package com.aitutor.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.core.importer.Locations;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameEndingWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/** 모듈과 패키지의 의존 방향을 검사한다. */
class ModuleBoundaryTests {
    private static JavaClasses classes;

    @BeforeAll
    static void importProductionClasses() {
        var locations = new HashSet<>(Locations.ofPackage("com.aitutor"));
        Arrays.stream(System.getProperty("aitutor.test.admin-classes").split(File.pathSeparator))
            .map(directory -> Location.of(Path.of(directory)))
            .forEach(locations::add);
        classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importLocations(locations);
        assertThat(classes.containPackage("com.aitutor.app.admin.subject.web")).isTrue();
        assertThat(classes.containPackage("com.aitutor.app.learning.study.web")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"account", "catalog", "learning"})
    void internalPackagesStayInsideTheirContext(String context) {
        String module = "com.aitutor.context." + context;
        noClasses().that().resideOutsideOfPackage(module + "..")
            .should().dependOnClassesThat().resideInAPackage(module + ".internal..")
            .check(classes);
    }

    @Test
    void contextModelsDoNotDependOnPersistenceOrWeb() {
        noClasses().that().resideInAPackage("com.aitutor.context..")
            .and().resideOutsideOfPackage("..internal..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework.web..")
            .check(classes);
    }

    @Test
    void contextModelsDoNotDependOnJwtLibraries() {
        noClasses().that().resideInAPackage("com.aitutor.context..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("com.nimbusds..", "org.springframework.security.oauth2..")
            .check(classes);
    }

    @Test
    void contextsDoNotDependOnAppsAdaptersOrSharedWeb() {
        noClasses().that().resideInAPackage("com.aitutor.context..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("com.aitutor.app..", "com.aitutor.adapter..", "com.aitutor.shared.web..")
            .check(classes);
    }

    @Test
    void learningContextRegistersNoServicesOrConfiguration() {
        noClasses().that().resideInAPackage("com.aitutor.context.learning..")
            .should().beAnnotatedWith(Service.class)
            .orShould().beAnnotatedWith(Component.class)
            .orShould().beAnnotatedWith(Configuration.class)
            .check(classes);
    }

    @Test
    void appWebGoesThroughApplicationServices() {
        noClasses().that().resideInAPackage("com.aitutor.app..web..")
            .should().dependOnClassesThat(resideInAnyPackage("com.aitutor.context..")
                .and(simpleNameEndingWith("Repository").or(simpleNameEndingWith("Port"))))
            .check(classes);
    }
}
