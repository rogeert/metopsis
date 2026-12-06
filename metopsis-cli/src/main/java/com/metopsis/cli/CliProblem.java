package com.metopsis.cli;

import com.metopsis.core.MetopsisException;

/** A problem reported as one line on stderr, with the exit code it maps to. */
final class CliProblem extends MetopsisException {

  private final int exitCode;

  CliProblem(int exitCode, String message) {
    super(message);
    this.exitCode = exitCode;
  }

  int exitCode() {
    return exitCode;
  }
}
