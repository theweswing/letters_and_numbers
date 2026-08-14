package dev.lettersandnumbers.api.logging;

import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;

/**
 * Emits {@code tx.begin} / {@code tx.commit} / {@code tx.rollback} for every {@code @Transactional}
 * boundary — docs/07-LOGGING-AND-MONITORING.md §4.2, non-negotiable #9 in CLAUDE.md. Registered
 * automatically: Spring Boot 4's {@code ExecutionListenersTransactionManagerCustomizer} wires every
 * {@link TransactionExecutionListener} bean into the transaction manager, so nothing else needs to
 * reference this class by name.
 *
 * <p>{@code beforeBegin}/{@code beforeCommit}/{@code beforeRollback} are intentionally unused — the
 * pair this codebase cares about is begin/end, not a four-phase trace.
 */
@Component
public class TxLoggingListener implements TransactionExecutionListener {

  @Override
  public void afterBegin(TransactionExecution transaction, Throwable failure) {
    if (failure != null) {
      // The transaction never actually started — nothing to pair with a later commit/rollback.
      return;
    }
    DbTimingContext.current()
        .ifPresent(
            context -> {
              int txId = context.beginTx();
              SafeLog.txBegin(txId, transaction.getTransactionName(), transaction.isReadOnly());
            });
  }

  @Override
  public void afterCommit(TransactionExecution transaction, Throwable failure) {
    if (failure != null) {
      // A commit that throws triggers Spring's doRollbackOnCommitException, which calls
      // afterRollback right after this — defer to that callback so the frame is popped and
      // logged exactly once, as a rollback with the real cause rather than a fake commit.
      return;
    }
    DbTimingContext.current()
        .ifPresent(
            context -> {
              DbTimingContext.TxFrame frame = context.endTx();
              if (frame == null) {
                return;
              }
              double durationMs = frame.durationMs(System.nanoTime());
              int statements = frame.statementsSince(context.queries());
              double dbMillis = frame.millisSince(context.totalMillis());
              SafeLog.txCommit(
                  frame.txId(), transaction.getTransactionName(), durationMs, statements, dbMillis);
            });
  }

  @Override
  public void afterRollback(TransactionExecution transaction, Throwable failure) {
    DbTimingContext.current()
        .ifPresent(
            context -> {
              DbTimingContext.TxFrame frame = context.endTx();
              if (frame == null) {
                return;
              }
              double durationMs = frame.durationMs(System.nanoTime());
              int statements = frame.statementsSince(context.queries());
              double dbMillis = frame.millisSince(context.totalMillis());
              String cause = failure != null ? failure.getClass().getName() : "UNKNOWN";
              SafeLog.txRollback(
                  frame.txId(),
                  transaction.getTransactionName(),
                  durationMs,
                  statements,
                  dbMillis,
                  cause);
            });
  }
}
