package com.metopsis.server.api;

import com.metopsis.api.ProblemView;
import com.metopsis.jobs.spec.JobFileException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps domain exceptions to RFC 9457 problem details. Spring's own exceptions (validation,
 * {@code ResponseStatusException}) are rendered by Boot's problem-details support.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

  public ApiExceptionHandler() {}

  /** Every problem of the job file at once, with its path ({@code problems}). */
  @ExceptionHandler(JobFileException.class)
  public ProblemDetail jobFile(JobFileException e) {
    List<ProblemView> problems = e.problems().stream().map(p -> new ProblemView(p.path(), p.message())).toList();
    ProblemDetail detail =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST, problems.size() == 1 ? "1 problem in the job file" : problems.size() + " problems in the job file");
    detail.setTitle("Invalid job file");
    detail.setProperty("problems", problems);
    return detail;
  }

  /** E.g. an unknown pool or a task type without handler on this server. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ProblemDetail illegalArgument(IllegalArgumentException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
  }

  /** E.g. a retry racing a status change. */
  @ExceptionHandler(IllegalStateException.class)
  public ProblemDetail illegalState(IllegalStateException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
  }

  /** Probing or planning was interrupted (shutdown): restore the flag, answer 503. */
  @ExceptionHandler(InterruptedException.class)
  public ProblemDetail interrupted(InterruptedException e) {
    Thread.currentThread().interrupt();
    LOG.debug("Request interrupted", e);
    return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Interrupted; the server is shutting down");
  }
}
