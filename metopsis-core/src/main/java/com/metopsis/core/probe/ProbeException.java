package com.metopsis.core.probe;

import com.metopsis.core.MetopsisException;

/** FFprobe could not read the input, or its output could not be interpreted. */
public class ProbeException extends MetopsisException {

  public ProbeException(String message) {
    super(message);
  }

  public ProbeException(String message, Throwable cause) {
    super(message, cause);
  }
}
