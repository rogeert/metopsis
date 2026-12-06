package com.metopsis.server.api;

import com.metopsis.api.ProblemView;
import com.metopsis.core.MetopsisException;
import com.metopsis.jobs.EngineStoppedException;
import com.metopsis.jobs.IllegalJobTransitionException;
import com.metopsis.jobs.JobNotFinishedException;
import com.metopsis.jobs.JobRejectedException;
import com.metopsis.jobs.UnknownJobException;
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
 *
 * <p>Only Metopsis' own exception types are mapped: a stray {@code IllegalArgumentException} or
 * {@code IllegalStateException} is a server bug and must surface as 500, not as a client error
 * carrying internal details.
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

  /** An unknown pool or a task type without handler on this server. */
  @ExceptionHandler(JobRejectedException.class)
  public ProblemDetail rejected(JobRejectedException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
  }

  @ExceptionHandler(UnknownJobException.class)
  public ProblemDetail unknown(UnknownJobException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
  }

  /** A retry racing a status change. */
  @ExceptionHandler({JobNotFinishedException.class, IllegalJobTransitionException.class})
  public ProblemDetail conflict(MetopsisException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler(EngineStoppedException.class)
  public ProblemDetail stopped(EngineStoppedException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "The server is shutting down");
  }

  /** Probing or planning was interrupted (shutdown): restore the flag, answer 503. */
  @ExceptionHandler(InterruptedException.class)
  public ProblemDetail interrupted(InterruptedException e) {
    Thread.currentThread().interrupt();
    LOG.debug("Request interrupted", e);
    return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Interrupted; the server is shutting down");
  }
}
