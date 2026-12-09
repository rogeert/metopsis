package com.metopsis.engine.jobfile.internal;

import com.metopsis.engine.jobfile.JobFileException;
import com.metopsis.engine.jobfile.Problem;
import java.util.ArrayList;
import java.util.List;

/** Collects problems so a single run reports everything wrong with a file. */
public final class Problems {

  private final List<Problem> problems = new ArrayList<>();

  public void add(String path, String message) {
    problems.add(new Problem(path, message));
  }

  public boolean isEmpty() {
    return problems.isEmpty();
  }

  public void throwIfAny() {
    if (!problems.isEmpty()) {
      throw new JobFileException(problems);
    }
  }
}
