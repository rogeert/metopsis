package com.metopsis.server.api;

import com.metopsis.server.api.view.ProblemView;
import com.metopsis.core.MetopsisException;
import com.metopsis.core.probe.ProbeException;
import com.metopsis.engine.EngineStoppedException;
import com.metopsis.engine.IllegalJobTransitionException;
import com.metopsis.engine.JobNotFinishedException;
import com.metopsis.engine.JobRejectedException;
import com.metopsis.engine.UnknownJobException;
import com.metopsis.engine.jobfile.JobFileException;
import com.metopsis.server.library.SourceAccessException;
import com.metopsis.server.library.PlacementException;
import com.metopsis.server.playback.PlaybackException;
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

  /** A source path that does not exist, or that the roots do not allow. */
  @ExceptionHandler(SourceAccessException.class)
  public ProblemDetail source(SourceAccessException e) {
    HttpStatus status =
        switch (e.reason()) {
          case NOT_FOUND -> HttpStatus.NOT_FOUND;
          case OUTSIDE_ROOT -> HttpStatus.FORBIDDEN;
          case NOT_A_FOLDER, NOT_MEDIA -> HttpStatus.BAD_REQUEST;
          case UNREADABLE -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
    return ProblemDetail.forStatusAndDetail(status, e.getMessage());
  }

  /** A file FFprobe cannot read as media. */
  @ExceptionHandler(ProbeException.class)
  public ProblemDetail probe(ProbeException e) {
    ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    detail.setTitle("Not readable as media");
    return detail;
  }

  /**
   * A title that cannot be placed: {@code field} names the request part at fault ({@code title},
   * {@code folderTemplate}, {@code fileTemplate}, or {@code library} when none is configured), and
   * {@code position} the template character, when there is one.
   */
  @ExceptionHandler(PlacementException.class)
  public ProblemDetail placement(PlacementException e) {
    ProblemDetail detail =
        ProblemDetail.forStatusAndDetail(
            e.field() == PlacementException.Field.LIBRARY ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST, e.getMessage());
    detail.setTitle("Cannot place the title");
    detail.setProperty("field", e.field().jsonName());
    if (e.position() >= 0) {
      detail.setProperty("position", e.position());
    }
    return detail;
  }

  /** Playback not configured, an unknown package, or a link parameter that is not allowed. */
  @ExceptionHandler(PlaybackException.class)
  public ProblemDetail playback(PlaybackException e) {
    HttpStatus status =
        switch (e.reason()) {
          case NOT_CONFIGURED -> HttpStatus.CONFLICT;
          case NOT_FOUND -> HttpStatus.NOT_FOUND;
          case INVALID -> HttpStatus.BAD_REQUEST;
          case UNREADABLE -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
    return ProblemDetail.forStatusAndDetail(status, e.getMessage());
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
