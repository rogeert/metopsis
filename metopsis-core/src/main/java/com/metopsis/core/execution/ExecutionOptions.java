package com.metopsis.core.execution;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * How a process is run and supervised.
 *
 * @param timeout hard deadline after which the process is stopped and the result is {@link
 *     ExecutionResult.TimedOut}; empty for none
 * @param gracePeriod how long FFmpeg gets to finish writing after a stop request ({@code q} on
 *     stdin) before it is sent SIGTERM, and again before it is killed
 * @param progressListener receives progress reports
 * @param logListener receives every log line
 * @param logTailSize how many recent log lines are kept for the result
 * @param workingDirectory process working directory; empty inherits the JVM's
 * @param environment extra environment variables
 * @param destroyOnJvmExit whether a still-running process is stopped when the JVM shuts down
 */
public record ExecutionOptions(
    Optional<Duration> timeout,
    Duration gracePeriod,
    ProgressListener progressListener,
    LogListener logListener,
    int logTailSize,
    Optional<Path> workingDirectory,
    Map<String, String> environment,
    boolean destroyOnJvmExit) {

  public static final Duration DEFAULT_GRACE_PERIOD = Duration.ofSeconds(10);
  public static final int DEFAULT_LOG_TAIL_SIZE = 200;

  public ExecutionOptions {
    Objects.requireNonNull(timeout, "timeout");
    timeout.ifPresent(t -> requirePositive(t, "timeout"));
    requirePositive(gracePeriod, "gracePeriod");
    Objects.requireNonNull(progressListener, "progressListener");
    Objects.requireNonNull(logListener, "logListener");
    if (logTailSize < 1) {
      throw new IllegalArgumentException("logTailSize must be >= 1");
    }
    Objects.requireNonNull(workingDirectory, "workingDirectory");
    environment = Map.copyOf(environment);
  }

  public static ExecutionOptions defaults() {
    return new ExecutionOptions(
        Optional.empty(),
        DEFAULT_GRACE_PERIOD,
        ProgressListener.NONE,
        LogListener.NONE,
        DEFAULT_LOG_TAIL_SIZE,
        Optional.empty(),
        Map.of(),
        true);
  }

  public ExecutionOptions withTimeout(Duration value) {
    return new ExecutionOptions(
        Optional.of(value), gracePeriod, progressListener, logListener, logTailSize,
        workingDirectory, environment, destroyOnJvmExit);
  }

  public ExecutionOptions withGracePeriod(Duration value) {
    return new ExecutionOptions(
        timeout, value, progressListener, logListener, logTailSize, workingDirectory, environment,
        destroyOnJvmExit);
  }

  public ExecutionOptions onProgress(ProgressListener value) {
    return new ExecutionOptions(
        timeout, gracePeriod, value, logListener, logTailSize, workingDirectory, environment,
        destroyOnJvmExit);
  }

  public ExecutionOptions onLog(LogListener value) {
    return new ExecutionOptions(
        timeout, gracePeriod, progressListener, value, logTailSize, workingDirectory, environment,
        destroyOnJvmExit);
  }

  public ExecutionOptions withLogTailSize(int value) {
    return new ExecutionOptions(
        timeout, gracePeriod, progressListener, logListener, value, workingDirectory, environment,
        destroyOnJvmExit);
  }

  public ExecutionOptions withWorkingDirectory(Path value) {
    return new ExecutionOptions(
        timeout, gracePeriod, progressListener, logListener, logTailSize, Optional.of(value),
        environment, destroyOnJvmExit);
  }

  public ExecutionOptions withEnvironment(String name, String value) {
    Map<String, String> env = new HashMap<>(environment);
    env.put(name, value);
    return new ExecutionOptions(
        timeout, gracePeriod, progressListener, logListener, logTailSize, workingDirectory, env,
        destroyOnJvmExit);
  }

  public ExecutionOptions withDestroyOnJvmExit(boolean value) {
    return new ExecutionOptions(
        timeout, gracePeriod, progressListener, logListener, logTailSize, workingDirectory,
        environment, value);
  }

  private static void requirePositive(Duration d, String name) {
    Objects.requireNonNull(d, name);
    if (d.isNegative() || d.isZero()) {
      throw new IllegalArgumentException(name + " must be positive");
    }
  }
}
