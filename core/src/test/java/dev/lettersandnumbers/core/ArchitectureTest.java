package dev.lettersandnumbers.core;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

/**
 * Enforces non-negotiable #7 from CLAUDE.md: {@code core} stays pure. No Spring, no JPA, no I/O.
 * This is the test a reviewer runs when a PR adds a dependency here — if it fails, the dependency
 * does not belong in this module.
 */
class ArchitectureTest {

  private static final JavaClasses CORE_CLASSES =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("dev.lettersandnumbers.core");

  @Test
  void doesNotDependOnSpring() {
    ArchRule rule =
        noClasses()
            .that()
            .resideInAPackage("dev.lettersandnumbers.core..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework..");
    rule.check(CORE_CLASSES);
  }

  @Test
  void doesNotDependOnJpa() {
    ArchRule rule =
        noClasses()
            .that()
            .resideInAPackage("dev.lettersandnumbers.core..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("jakarta.persistence..", "org.hibernate..");
    rule.check(CORE_CLASSES);
  }

  @Test
  void doesNotPerformFileOrNetworkIO() {
    // I/O in `core` almost always shows up as java.io / java.nio.file / java.net usage.
    // Value types and pure algorithms never need any of the three.
    ArchRule rule =
        noClasses()
            .that()
            .resideInAPackage("dev.lettersandnumbers.core..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("java.io", "java.nio.file", "java.net");
    rule.check(CORE_CLASSES);
  }
}
