package com.metopsis.engine;

import com.metopsis.core.MetopsisException;

/**
 * This engine cannot run the submitted job: its pool is not configured here, or its task type has
 * no handler. A property of the submission, not of the engine's state.
 */
public class JobRejectedException extends MetopsisException {

  public JobRejectedException(String message) {
    super(message);
  }
}
