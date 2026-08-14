package dev.lettersandnumbers.api.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides a classic Jackson 2 {@link ObjectMapper} bean. Spring Boot 4's own {@code
 * JacksonAutoConfiguration} (module {@code spring-boot-jackson}) only builds Jackson 3's {@code
 * tools.jackson.databind.json.JsonMapper} — confirmed by inspecting its class file, which exposes
 * no {@code ObjectMapper} bean at all. The rest of this codebase is deliberately pinned to classic
 * Jackson 2.x (root {@code pom.xml}; {@code jjwt-jackson} and springdoc both require it), so this
 * fills the gap by hand rather than migrating everything to Jackson 3. Spring MVC's own
 * request/response (de)serialisation goes through Boot's Jackson-3-based converter regardless —
 * this bean is only for the code that asks for an {@code ObjectMapper} directly, e.g. {@code
 * NumberPlayService} serialising a step list into the {@code number_play.steps} jsonb column.
 */
@Configuration
public class JacksonConfig {

  @Bean
  public ObjectMapper objectMapper() {
    return new ObjectMapper()
        // docs/06-SECURITY.md §5: reject unrecognised fields. Polymorphic type handling is
        // never opted into (no @JsonTypeInfo anywhere), so there's nothing to disable there.
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
  }
}
