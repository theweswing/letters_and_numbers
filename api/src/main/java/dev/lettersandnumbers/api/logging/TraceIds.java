package dev.lettersandnumbers.api.logging;

import java.security.SecureRandom;
import java.util.regex.Pattern;

/**
 * Trace and span id generation and validation, per docs/07-LOGGING-AND-MONITORING.md §2.2.
 *
 * <p>A malformed or oversized inbound id is never propagated — a client-controlled string landing
 * unfiltered in every log line for a request is a log-injection vector, so anything that doesn't
 * match these patterns is discarded and replaced with a freshly generated id.
 */
final class TraceIds {

  private static final Pattern TRACE_ID = Pattern.compile("^[0-9a-f]{32}$");
  private static final Pattern SPAN_ID = Pattern.compile("^[0-9a-f]{16}$");
  private static final SecureRandom RANDOM = new SecureRandom();

  private TraceIds() {}

  static boolean isValidTraceId(String candidate) {
    return candidate != null && TRACE_ID.matcher(candidate).matches();
  }

  static boolean isValidSpanId(String candidate) {
    return candidate != null && SPAN_ID.matcher(candidate).matches();
  }

  static String newTraceId() {
    return hex(16);
  }

  static String newSpanId() {
    return hex(8);
  }

  private static String hex(int byteLength) {
    byte[] bytes = new byte[byteLength];
    RANDOM.nextBytes(bytes);
    StringBuilder sb = new StringBuilder(byteLength * 2);
    for (byte b : bytes) {
      sb.append(String.format("%02x", b));
    }
    return sb.toString();
  }
}
