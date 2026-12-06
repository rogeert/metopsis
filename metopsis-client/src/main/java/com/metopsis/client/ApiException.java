package com.metopsis.client;

import com.metopsis.api.ProblemView;
import com.metopsis.core.MetopsisException;
import java.util.List;
import java.util.Objects;

/**
 * The server answered with an error (an RFC 9457 problem): the message is its {@code detail}, or
 * its {@code title} when there is none.
 */
public class ApiException extends MetopsisException {

  private final int status;
  private final String title;
  private final List<ProblemView> problems;

  /**
   * @param problems the job-file problems ({@code problems} member), empty for other errors
   */
  public ApiException(int status, String title, String detail, List<ProblemView> problems) {
    super(detail != null && !detail.isBlank() ? detail : Objects.requireNonNullElse(title, "HTTP " + status));
    this.status = status;
    this.title = title;
    this.problems = List.copyOf(problems);
  }

  public int status() {
    return status;
  }

  /** The problem's title, e.g. "Not Found"; null if the server sent none. */
  public String title() {
    return title;
  }

  /** Every problem of an invalid job file, with its path. Empty for other errors. */
  public List<ProblemView> problems() {
    return problems;
  }
}
