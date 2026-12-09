package com.metopsis.core.media.packaging;

import com.metopsis.core.MetopsisException;
import com.metopsis.core.execution.ExecutionResult;
import com.metopsis.core.execution.FFmpegExecutionException;
import java.util.Optional;

/** A packaging step did not succeed. */
public class PackagingException extends MetopsisException {

  private final String stepId;
  private final transient ExecutionResult result;

  public PackagingException(String stepId, ExecutionResult result) {
    super("Step '" + stepId + "' failed: " + new FFmpegExecutionException(result).getMessage());
    this.stepId = stepId;
    this.result = result;
  }

  public PackagingException(String stepId, String message, Throwable cause) {
    super("Step '" + stepId + "' failed: " + message, cause);
    this.stepId = stepId;
    this.result = null;
  }

  public String stepId() {
    return stepId;
  }

  /** The FFmpeg result, for encode steps. */
  public Optional<ExecutionResult> result() {
    return Optional.ofNullable(result);
  }
}
