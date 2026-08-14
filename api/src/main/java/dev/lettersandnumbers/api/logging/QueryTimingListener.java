package dev.lettersandnumbers.api.logging;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ttddyy.dsproxy.ExecutionInfo;
import net.ttddyy.dsproxy.QueryInfo;
import net.ttddyy.dsproxy.listener.QueryExecutionListener;
import org.springframework.stereotype.Component;

/**
 * Wired around the {@link javax.sql.DataSource} in {@code config.DataSourceProxyConfig} —
 * docs/07-LOGGING-AND-MONITORING.md §6.1. Every statement updates the current thread's {@link
 * DbTimingContext} (so {@code request.end} can report {@code dbQueries}/{@code dbMillis}) and, for
 * statements over 50ms, emits {@code db.slow} regardless of log level.
 *
 * <p>Only ever logs the parameterised SQL template — {@code QueryInfo#getQuery()} returns the
 * driver-level text with {@code ?} placeholders, never bound values, so there's nothing here for a
 * PII scan to catch.
 */
@Component
public class QueryTimingListener implements QueryExecutionListener {

  private static final long SLOW_THRESHOLD_MILLIS = 50;
  private static final Pattern TABLE_PATTERN =
      Pattern.compile("(?i)\\b(?:FROM|INTO|UPDATE|TABLE)\\s+\"?([a-zA-Z_][a-zA-Z0-9_]*)\"?");

  @Override
  public void beforeQuery(ExecutionInfo executionInfo, List<QueryInfo> queryInfoList) {
    // Timing is read from ExecutionInfo#getElapsedTime() in afterQuery instead — datasource-proxy
    // measures it for us, so there's nothing to start here.
  }

  @Override
  public void afterQuery(ExecutionInfo executionInfo, List<QueryInfo> queryInfoList) {
    double millis = executionInfo.getElapsedTime();
    String sql = queryInfoList.isEmpty() ? "" : queryInfoList.get(0).getQuery();
    String operation = operationOf(sql);
    boolean write =
        operation.equals("INSERT") || operation.equals("UPDATE") || operation.equals("DELETE");

    DbTimingContext.current().ifPresent(context -> context.recordStatement(write, millis));
    Integer txId = DbTimingContext.current().map(DbTimingContext::currentTxId).orElse(null);

    if (millis >= SLOW_THRESHOLD_MILLIS) {
      SafeLog.dbSlow(txId, millis, operation, tableOf(sql), sqlHash(sql), sql);
    } else {
      SafeLog.dbStatement(txId, millis, operation, tableOf(sql), sqlHash(sql), sql);
    }
  }

  private static String operationOf(String sql) {
    String trimmed = sql.stripLeading();
    int space = trimmed.indexOf(' ');
    String first = (space < 0 ? trimmed : trimmed.substring(0, space)).toUpperCase(Locale.ROOT);
    return switch (first) {
      case "SELECT", "INSERT", "UPDATE", "DELETE" -> first;
      default -> "OTHER";
    };
  }

  private static String tableOf(String sql) {
    Matcher matcher = TABLE_PATTERN.matcher(sql);
    return matcher.find() ? matcher.group(1) : "unknown";
  }

  /** A stable grouping key for the (long) template string — not a security hash. */
  private static String sqlHash(String sql) {
    return Integer.toHexString(sql.hashCode());
  }
}
