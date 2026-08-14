package dev.lettersandnumbers.api.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Every error response is {@code application/problem+json} (RFC 9457) carrying a stable {@code
 * error} code — docs/01-ARCHITECTURE.md §4.4. An unexpected exception never leaks its message or
 * stack trace to the client (docs/07-LOGGING-AND-MONITORING.md §5.3) — it's logged server-side at
 * {@code ERROR} with the exception class name, and the client gets a generic body pointing at the
 * trace id {@link dev.lettersandnumbers.api.logging.TraceFilter} already stamped on the response.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  @ExceptionHandler(ApiException.class)
  public ResponseEntity<ProblemDetail> handleApiException(ApiException exception) {
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
    problem.setProperty("error", exception.errorCode());

    HttpHeaders headers = new HttpHeaders();
    if (exception instanceof IllegalStepApiException illegalStep) {
      problem.setProperty("stepIndex", illegalStep.stepIndex());
    }
    if (exception instanceof RateLimitedException rateLimited) {
      headers.add("Retry-After", Long.toString(rateLimited.retryAfterSeconds()));
    }

    return ResponseEntity.status(exception.status()).headers(headers).body(problem);
  }

  @ExceptionHandler(Exception.class)
  public ProblemDetail handleUnexpected(Exception exception) {
    log.error("Unhandled exception: {}", exception.getClass().getName(), exception);
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    problem.setProperty("error", "INTERNAL_ERROR");
    return problem;
  }
}
