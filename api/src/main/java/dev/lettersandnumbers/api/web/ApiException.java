package dev.lettersandnumbers.api.web;

import org.springframework.http.HttpStatus;

/**
 * Base for every domain exception the API surfaces as {@code application/problem+json} (RFC 9457) —
 * docs/01-ARCHITECTURE.md §4.4. {@code errorCode} is the stable, machine-readable string a client
 * branches on; {@code getMessage()} stays human-readable and, per docs/07-LOGGING-AND-MONITORING.md
 * §5.3, is never itself logged verbatim from an exception path that might carry player input.
 */
public abstract class ApiException extends RuntimeException {

  private final HttpStatus status;
  private final String errorCode;

  protected ApiException(HttpStatus status, String errorCode, String message) {
    super(message);
    this.status = status;
    this.errorCode = errorCode;
  }

  public HttpStatus status() {
    return status;
  }

  public String errorCode() {
    return errorCode;
  }
}
