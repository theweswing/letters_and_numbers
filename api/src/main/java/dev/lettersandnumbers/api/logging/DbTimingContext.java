package dev.lettersandnumbers.api.logging;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;

/**
 * Request-scoped DB timing counters — docs/07-LOGGING-AND-MONITORING.md §6.1. {@link TraceFilter}
 * opens one of these per request and clears it in its {@code finally} block; {@link
 * QueryTimingListener} (wired around the {@link javax.sql.DataSource} in {@code
 * config.DataSourceProxyConfig}) and {@link TxLoggingListener} (wired via Spring's {@code
 * TransactionExecutionListener} hook) both read and update whichever instance is current on this
 * thread.
 *
 * <p>Thread-local rather than a Spring request-scoped bean: every DB call in this codebase happens
 * synchronously on the servlet-handling thread (no {@code @Async}, no reactive stack), so a plain
 * {@code ThreadLocal} is simpler and avoids scoped-proxy overhead. Docs/07 §2.3's warning about
 * thread-local state not surviving an executor hop doesn't apply here for the same reason it
 * doesn't apply to the MDC.
 */
public final class DbTimingContext {

  private static final ThreadLocal<DbTimingContext> CURRENT = new ThreadLocal<>();

  private int queries;
  private double totalMillis;
  private double readMillis;
  private double writeMillis;
  private int txCounter;
  private final Deque<TxFrame> txStack = new ArrayDeque<>();

  private DbTimingContext() {}

  /** Opens a fresh context for the current thread, discarding any previous one. */
  public static DbTimingContext start() {
    DbTimingContext context = new DbTimingContext();
    CURRENT.set(context);
    return context;
  }

  public static Optional<DbTimingContext> current() {
    return Optional.ofNullable(CURRENT.get());
  }

  public static void clear() {
    CURRENT.remove();
  }

  /** Called by {@link QueryTimingListener} after every JDBC statement. */
  public void recordStatement(boolean write, double millis) {
    queries++;
    totalMillis += millis;
    if (write) {
      writeMillis += millis;
    } else {
      readMillis += millis;
    }
  }

  /** Called by {@link TxLoggingListener} when a {@code @Transactional} boundary opens. */
  public int beginTx() {
    int txId = ++txCounter;
    txStack.push(new TxFrame(txId, System.nanoTime(), queries, totalMillis));
    return txId;
  }

  /** Called by {@link TxLoggingListener} when a transaction commits or rolls back. */
  public TxFrame endTx() {
    return txStack.isEmpty() ? null : txStack.pop();
  }

  /** The innermost open transaction's id, or {@code null} if no transaction is active. */
  public Integer currentTxId() {
    return txStack.isEmpty() ? null : txStack.peek().txId();
  }

  public int queries() {
    return queries;
  }

  public double totalMillis() {
    return totalMillis;
  }

  public double readMillis() {
    return readMillis;
  }

  public double writeMillis() {
    return writeMillis;
  }

  /** A snapshot taken at {@code tx.begin}, diffed against current totals at commit/rollback. */
  public record TxFrame(int txId, long startNanos, int queriesAtStart, double millisAtStart) {

    public double durationMs(long nowNanos) {
      return (nowNanos - startNanos) / 1_000_000.0;
    }

    public int statementsSince(int currentQueries) {
      return currentQueries - queriesAtStart;
    }

    public double millisSince(double currentTotalMillis) {
      return currentTotalMillis - millisAtStart;
    }
  }
}
