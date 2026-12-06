package com.metopsis.core.execution;

import com.metopsis.core.MetopsisException;

/** Thrown by {@link ExecutionResult#orThrow()} for any non-successful result. */
public class FFmpegExecutionException extends MetopsisException {

  private final transient ExecutionResult result;

  public FFmpegExecutionException(ExecutionResult result) {
    super(describe(result));
    this.result = result;
  }

  public ExecutionResult result() {
    return result;
  }

  private static String describe(ExecutionResult result) {
    String executable = result.commandLine().isEmpty() ? "process" : result.commandLine().getFirst();
    return switch (result) {
      case ExecutionResult.Succeeded s -> executable + " succeeded";
      case ExecutionResult.Failed f ->
          executable + " exited with code " + f.exitCode() + ": " + f.errorSummary();
      case ExecutionResult.Cancelled c -> executable + " was cancelled after " + c.elapsed();
      case ExecutionResult.TimedOut t -> executable + " timed out after " + t.timeout();
    };
  }
}
