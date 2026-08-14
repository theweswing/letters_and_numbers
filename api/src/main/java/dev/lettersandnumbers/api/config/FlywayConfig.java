package dev.lettersandnumbers.api.config;

import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.AbstractDependsOnBeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.AbstractEntityManagerFactoryBean;

/**
 * Runs the Flyway migration at startup. Spring Boot 4 dropped {@code FlywayAutoConfiguration} (and
 * the whole {@code org.springframework.boot.autoconfigure.flyway} package) — confirmed by its
 * absence from every module in the 4.1.0 dependency tree, not assumed. Wiring it back by hand is
 * now our problem, including the piece that's easy to miss: real {@code FlywayAutoConfiguration}
 * also forces every {@code EntityManagerFactory} bean to depend on the migration, so Hibernate's
 * {@code ddl-auto=validate} never runs before the schema exists. Without {@link
 * FlywayJpaDependencyPostProcessor} below, that ordering is pure luck — and once M2 added
 * {@code @Entity} classes, the luck ran out (a fresh context occasionally built {@code
 * entityManagerFactory} before this bean, failing validation against tables that hadn't been
 * created yet).
 */
@Configuration
public class FlywayConfig {

  public FlywayConfig(DataSource dataSource) {
    Flyway.configure().dataSource(dataSource).load().migrate();
  }

  /**
   * Mirrors {@code FlywayAutoConfiguration}'s own {@code
   * EntityManagerFactoryDependsOnPostProcessor} — every bean assignable to {@link
   * EntityManagerFactory} or {@link AbstractEntityManagerFactoryBean} gets an explicit {@code
   * depends-on} the {@code flywayConfig} bean (this class's default bean name), so the container
   * always creates it first.
   */
  @Bean
  static FlywayJpaDependencyPostProcessor flywayJpaDependencyPostProcessor() {
    return new FlywayJpaDependencyPostProcessor();
  }

  static class FlywayJpaDependencyPostProcessor extends AbstractDependsOnBeanFactoryPostProcessor {
    FlywayJpaDependencyPostProcessor() {
      super(EntityManagerFactory.class, AbstractEntityManagerFactoryBean.class, "flywayConfig");
    }
  }
}
