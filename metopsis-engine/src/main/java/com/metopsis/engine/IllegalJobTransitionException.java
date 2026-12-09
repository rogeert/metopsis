package com.metopsis.engine;

import com.metopsis.core.MetopsisException;
import java.util.Set;

/** A transition was attempted from a status that does not allow it. */
public class IllegalJobTransitionException extends MetopsisException {

  private final JobStatus current;

  public IllegalJobTransitionException(JobId id, JobStatus current, Set<JobStatus> allowed) {
    super("Job " + id + " is " + current + "; this transition requires one of " + allowed);
    this.current = current;
  }

  public JobStatus current() {
    return current;
  }
}
