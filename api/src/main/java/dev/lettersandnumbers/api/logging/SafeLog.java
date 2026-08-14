package dev.lettersandnumbers.api.logging;

import static net.logstash.logback.argument.StructuredArguments.kv;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The only place request-lifecycle events are logged from. Exposes allowlisted, typed field
 * builders rather than a generic {@code log.info("...", someObject)} escape hatch — see
 * docs/07-LOGGING-AND-MONITORING.md §5.3.1. A reviewer should be suspicious of any logging call in
 * this codebase that doesn't go through a helper like this one; a DTO's {@code toString()} is how
 * PII ends up in logs.
 *
 * <p>Fields not yet populated at M0 ({@code dbQueries}, {@code dbMillis}, {@code playerId}) land
 * with the M2 work that makes them meaningful — see docs/03-ROADMAP.md.
 */
public final class SafeLog {

  private static final Logger log = LoggerFactory.getLogger("dev.lettersandnumbers.api.request");

  private SafeLog() {}

  /** Emitted once, as early as the trace context is established. See §4.1. */
  public static void requestStart(String method, String route) {
    log.info(
        "request started", kv("event", "request.start"), kv("method", method), kv("route", route));
  }

  /**
   * Emitted exactly once per request, from a {@code finally} block, even when the request threw.
   * See §4.1. {@code appMillis = durationMs - dbMillis} — "are we slow, or is the database slow"
   * without a join.
   */
  public static void requestEnd(
      String method,
      String route,
      int status,
      long durationMs,
      int dbQueries,
      double dbMillis,
      double dbReadMillis,
      double dbWriteMillis) {
    log.info(
        "request finished",
        kv("event", "request.end"),
        kv("method", method),
        kv("route", route),
        kv("status", status),
        kv("outcome", outcomeFor(status)),
        kv("durationMs", durationMs),
        kv("dbQueries", dbQueries),
        kv("dbMillis", round(dbMillis)),
        kv("dbReadMillis", round(dbReadMillis)),
        kv("dbWriteMillis", round(dbWriteMillis)),
        kv("appMillis", round(durationMs - dbMillis)));
  }

  /** §6.2: an N+1 accident the moment it ships, not the moment someone notices the bill. */
  public static void dbNPlusOneSuspected(String route, int dbQueries) {
    log.warn(
        "suspiciously many queries for one request",
        kv("event", "db.n_plus_one_suspected"),
        kv("route", route),
        kv("dbQueries", dbQueries));
  }

  /**
   * §4.2: one line per {@code @Transactional} boundary. {@code txId} is a request-scoped counter,
   * not a database identifier — see {@link DbTimingContext}.
   */
  public static void txBegin(int txId, String txName, boolean readOnly) {
    log.info(
        "transaction begin",
        kv("event", "tx.begin"),
        kv("txId", txId),
        kv("txName", txName),
        kv("readOnly", readOnly));
  }

  public static void txCommit(
      int txId, String txName, double durationMs, int statements, double dbMillis) {
    log.info(
        "transaction commit",
        kv("event", "tx.commit"),
        kv("txId", txId),
        kv("txName", txName),
        kv("durationMs", round(durationMs)),
        kv("statements", statements),
        kv("dbMillis", round(dbMillis)));
  }

  /** {@code cause} is the exception's class name only — never its message; see §5.1. */
  public static void txRollback(
      int txId, String txName, double durationMs, int statements, double dbMillis, String cause) {
    log.warn(
        "transaction rollback",
        kv("event", "tx.rollback"),
        kv("txId", txId),
        kv("txName", txName),
        kv("durationMs", round(durationMs)),
        kv("statements", statements),
        kv("dbMillis", round(dbMillis)),
        kv("cause", cause));
  }

  /**
   * §6.1: every statement, off in production ({@code DEBUG}). Only the parameterised template is
   * ever logged — never bound values, which is where PII lives.
   */
  public static void dbStatement(
      Integer txId,
      double durationMs,
      String operation,
      String table,
      String sqlHash,
      String sqlTemplate) {
    log.debug(
        "statement executed",
        kv("event", "db.statement"),
        kv("txId", txId),
        kv("durationMs", round(durationMs)),
        kv("operation", operation),
        kv("table", table),
        kv("sqlHash", sqlHash),
        kv("sqlTemplate", sqlTemplate));
  }

  /** §6.1: any single statement over 50ms, regardless of log level configuration. */
  public static void dbSlow(
      Integer txId,
      double durationMs,
      String operation,
      String table,
      String sqlHash,
      String sqlTemplate) {
    log.warn(
        "slow statement",
        kv("event", "db.slow"),
        kv("txId", txId),
        kv("durationMs", round(durationMs)),
        kv("operation", operation),
        kv("table", table),
        kv("sqlHash", sqlHash),
        kv("sqlTemplate", sqlTemplate));
  }

  private static double round(double millis) {
    return Math.round(millis * 10) / 10.0;
  }

  /**
   * docs/07-LOGGING-AND-MONITORING.md §7: always logged, never sampled. {@code playerId} and {@code
   * traceId} are already on every line via MDC — only the event-specific fields are passed here.
   * {@code ipHash} is null for a player-keyed limit.
   */
  public static void securityRateLimited(String route, String limitKey, String ipHash) {
    log.warn(
        "rate limit exceeded",
        kv("event", "security.ratelimited"),
        kv("route", route),
        kv("limitKey", limitKey),
        kv("ipHash", ipHash));
  }

  /**
   * §4.1: one of {@code SUCCESS | CLIENT_ERROR | SERVER_ERROR | REJECTED}. 429 is classified
   * separately from other 4xx because it is an abuse-control decision, not a client mistake — the
   * field you actually want to alert on differs between the two.
   */
  private static String outcomeFor(int status) {
    if (status == 429) {
      return "REJECTED";
    }
    if (status >= 500) {
      return "SERVER_ERROR";
    }
    if (status >= 400) {
      return "CLIENT_ERROR";
    }
    return "SUCCESS";
  }
}
