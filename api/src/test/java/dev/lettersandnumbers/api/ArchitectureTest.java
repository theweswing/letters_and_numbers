package dev.lettersandnumbers.api;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

/**
 * Enforces the {@code api} module's own package-by-feature conventions from CLAUDE.md — the ones
 * that stay true by construction only as long as something checks them on every PR. Mirrors {@code
 * core.ArchitectureTest}'s role for non-negotiable #7.
 */
class ArchitectureTest {

  private static final JavaClasses API_CLASSES =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("dev.lettersandnumbers.api");

  @Test
  void controllersNeverTouchRepositoriesDirectly() {
    // "Controllers are thin: parse, delegate to a service, map to a DTO. No repository
    // access." — found and fixed a real violation of this in TodayController while writing
    // this rule; see TodayService.
    ArchRule rule =
        noClasses()
            .that()
            .haveSimpleNameEndingWith("Controller")
            .should()
            .dependOnClassesThat()
            .haveSimpleNameEndingWith("Repository");
    rule.check(API_CLASSES);
  }

  @Test
  void controllersAreAnnotatedRestControllers() {
    ArchRule rule =
        classes()
            .that()
            .haveSimpleNameEndingWith("Controller")
            .should()
            .beAnnotatedWith(org.springframework.web.bind.annotation.RestController.class);
    rule.check(API_CLASSES);
  }
}
