package dev.lettersandnumbers.api.security;

import dev.lettersandnumbers.api.logging.IpHasher;
import dev.lettersandnumbers.api.player.PlayerCookieAuthFilter;
import dev.lettersandnumbers.api.player.PlayerCookieCodec;
import dev.lettersandnumbers.api.player.PlayerService;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.CrossOriginResourcePolicyHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;

/**
 * Identity is entirely cookie-derived (docs/01-ARCHITECTURE.md §5) — there is no login form, no
 * server-side session, and no role model beyond "is a player," so most of what Spring Security
 * normally does is switched off. What's left: register {@link PlayerCookieAuthFilter} as the sole
 * authentication mechanism, and rely on {@code SameSite=Lax} + {@link OriginCheckFilter}
 * (docs/06-SECURITY.md §7) instead of a CSRF token dance — deliberately not adding one; it fails in
 * ways (token expiry mid-round) that don't apply here without adding real protection.
 *
 * <p>Filter order matters: {@link PlayerCookieAuthFilter} runs first so a player id is on the
 * security context before {@link RateLimitFilter} needs it to key non-IP limits, and {@link
 * OriginCheckFilter} runs before both — a cross-origin request should never even mint a player or
 * consume rate-limit budget.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

  @Bean
  public SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      OriginCheckFilter originCheckFilter,
      PlayerCookieAuthFilter playerCookieAuthFilter,
      RateLimitFilter rateLimitFilter)
      throws Exception {
    http.csrf(csrf -> csrf.disable())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // Every request is authenticated as *some* player by the time this check runs — the
        // filter always mints one rather than rejecting. Per-resource authorisation (a
        // player can only ever read their own data) happens in application code from the
        // cookie-derived id, never from a role check — docs/06-SECURITY.md §3.
        .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
        // docs/06-SECURITY.md §6: the full CSP with a document `default-src 'self'` belongs
        // to Caddy, serving the SPA's HTML (M8). This API never returns HTML, so it gets a
        // locked-down API-appropriate CSP instead — there is nothing here for a script to
        // load or a frame to embed, so deny all of it.
        .headers(
            headers ->
                headers
                    .contentTypeOptions(withDefaults -> {})
                    .httpStrictTransportSecurity(
                        hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(63072000))
                    .referrerPolicy(
                        referrer ->
                            referrer.policy(
                                ReferrerPolicyHeaderWriter.ReferrerPolicy
                                    .STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                    .frameOptions(frame -> frame.deny())
                    .crossOriginOpenerPolicy(
                        coop ->
                            coop.policy(
                                CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy
                                    .SAME_ORIGIN))
                    .crossOriginResourcePolicy(
                        corp ->
                            corp.policy(
                                CrossOriginResourcePolicyHeaderWriter.CrossOriginResourcePolicy
                                    .SAME_ORIGIN))
                    .addHeaderWriter(
                        new StaticHeadersWriter(
                            "Content-Security-Policy",
                            "default-src 'none'; frame-ancestors 'none'; base-uri 'none'"))
                    .addHeaderWriter(
                        new StaticHeadersWriter(
                            "Permissions-Policy",
                            "geolocation=(), camera=(), microphone=(), payment=(),"
                                + " interest-cohort=()")))
        .addFilterBefore(originCheckFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(playerCookieAuthFilter, OriginCheckFilter.class)
        .addFilterAfter(rateLimitFilter, PlayerCookieAuthFilter.class);
    return http.build();
  }

  @Bean
  public OriginCheckFilter originCheckFilter(
      @Value("${security.allowed-origin}") String allowedOrigin) {
    return new OriginCheckFilter(allowedOrigin);
  }

  @Bean
  public PlayerCookieAuthFilter playerCookieAuthFilter(
      PlayerCookieCodec codec, PlayerService playerService, Clock clock) {
    return new PlayerCookieAuthFilter(codec, playerService, clock);
  }

  @Bean
  public RateLimitFilter rateLimitFilter(RateLimiter rateLimiter, IpHasher ipHasher) {
    return new RateLimitFilter(rateLimiter, ipHasher);
  }

  /**
   * {@link PlayerCookieAuthFilter} and {@link RateLimitFilter} are {@code @Bean}s of type {@code
   * Filter}, which Spring Boot would otherwise auto-register a second time each as a plain servlet
   * filter — on top of Spring Security's own registration of them via {@code addFilterAfter} above.
   * Without this, every request would run each of them twice.
   */
  @Bean
  public FilterRegistrationBean<PlayerCookieAuthFilter> preventDuplicatePlayerCookieRegistration(
      PlayerCookieAuthFilter playerCookieAuthFilter) {
    FilterRegistrationBean<PlayerCookieAuthFilter> registration =
        new FilterRegistrationBean<>(playerCookieAuthFilter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  public FilterRegistrationBean<RateLimitFilter> preventDuplicateRateLimitRegistration(
      RateLimitFilter rateLimitFilter) {
    FilterRegistrationBean<RateLimitFilter> registration =
        new FilterRegistrationBean<>(rateLimitFilter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  public FilterRegistrationBean<OriginCheckFilter> preventDuplicateOriginCheckRegistration(
      OriginCheckFilter originCheckFilter) {
    FilterRegistrationBean<OriginCheckFilter> registration =
        new FilterRegistrationBean<>(originCheckFilter);
    registration.setEnabled(false);
    return registration;
  }
}
