package com.metopsis.engine;

import com.metopsis.core.MetopsisException;

/** The operation needs a finished job (e.g. {@link JobEngine#resubmit}), and this one is not. */
public class JobNotFinishedException extends MetopsisException {

  public JobNotFinishedException(JobId id, JobStatus status) {
    super("Job " + id + " is " + status + "; only finished jobs can be resubmitted");
  }
}
