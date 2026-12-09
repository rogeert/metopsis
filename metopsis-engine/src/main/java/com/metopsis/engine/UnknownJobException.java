package com.metopsis.engine;

import com.metopsis.core.MetopsisException;

/** No job with this id exists in the store. */
public class UnknownJobException extends MetopsisException {

  public UnknownJobException(JobId id) {
    super("Unknown job " + id);
  }
}
