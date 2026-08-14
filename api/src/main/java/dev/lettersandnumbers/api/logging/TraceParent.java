package dev.lettersandnumbers.api.logging;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Parses the W3C {@code traceparent} header: {@code 00-<32 hex trace id>-<16 hex parent span id>-<2
 * hex flags>}. See docs/07-LOGGING-AND-MONITORING.md §2.1–2.2.
 */
record TraceParent(String traceId, String parentSpanId) {

  private static final Pattern FORMAT =
      Pattern.compile("^00-([0-9a-f]{32})-([0-9a-f]{16})-[0-9a-f]{2}$");

  static Optional<TraceParent> parse(String header) {
    if (header == null) {
      return Optional.empty();
    }
    var matcher = FORMAT.matcher(header.trim());
    if (!matcher.matches()) {
      return Optional.empty();
    }
    return Optional.of(new TraceParent(matcher.group(1), matcher.group(2)));
  }
}
