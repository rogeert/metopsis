package com.metopsis.core;

/** Root of all exceptions thrown by Metopsis. Unchecked by design. */
public class MetopsisException extends RuntimeException {

  public MetopsisException(String message) {
    super(message);
  }

  public MetopsisException(String message, Throwable cause) {
    super(message, cause);
  }
}
