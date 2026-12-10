package com.metopsis.engine.jobfile;

import com.metopsis.core.MetopsisException;
import java.util.List;
import java.util.stream.Collectors;

/** A job file is invalid. Carries every problem found, not just the first. */
public class JobFileException extends MetopsisException {

  private final transient List<Problem> problems;

  public JobFileException(List<Problem> problems) {
    super(problems.size() == 1
        ? problems.getFirst().toString()
        : problems.size() + " problems:\n" + problems.stream().map(p -> "  - " + p).collect(Collectors.joining("\n")));
    this.problems = List.copyOf(problems);
  }

  public static JobFileException of(String path, String message) {
    return new JobFileException(List.of(new Problem(path, message)));
  }

  public List<Problem> problems() {
    return problems;
  }
}
