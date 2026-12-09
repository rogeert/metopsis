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
    return toBuilder().timeout(Optional.of(value)).build();
  }

  public ExecutionOptions withGracePeriod(Duration value) {
    return toBuilder().gracePeriod(value).build();
  }

  public ExecutionOptions onProgress(ProgressListener value) {
    return toBuilder().progressListener(value).build();
  }

  public ExecutionOptions onLog(LogListener value) {
    return toBuilder().logListener(value).build();
  }

  public ExecutionOptions withLogTailSize(int value) {
    return toBuilder().logTailSize(value).build();
  }

  public ExecutionOptions withWorkingDirectory(Path value) {
    return toBuilder().workingDirectory(Optional.of(value)).build();
  }

  public ExecutionOptions withEnvironment(String name, String value) {
    Map<String, String> env = new HashMap<>(environment);
    env.put(name, value);
    return toBuilder().environment(env).build();
  }

  public ExecutionOptions withDestroyOnJvmExit(boolean value) {
    return toBuilder().destroyOnJvmExit(value).build();
  }

  private static void requirePositive(Duration d, String name) {
    Objects.requireNonNull(d, name);
    if (d.isNegative() || d.isZero()) {
      throw new IllegalArgumentException(name + " must be positive");
    }
  }

  /** A builder holding these options' values, to change several at once. */
  public Builder toBuilder() {
    return new Builder(this);
  }

  /** Collects changes to execution options; {@link #build()} validates them together. */
  public static final class Builder {
    private Optional<Duration> timeout;
    private Duration gracePeriod;
    private ProgressListener progressListener;
    private LogListener logListener;
    private int logTailSize;
    private Optional<Path> workingDirectory;
    private Map<String, String> environment;
    private boolean destroyOnJvmExit;

    private Builder(ExecutionOptions from) {
      this.timeout = from.timeout;
      this.gracePeriod = from.gracePeriod;
      this.progressListener = from.progressListener;
      this.logListener = from.logListener;
      this.logTailSize = from.logTailSize;
      this.workingDirectory = from.workingDirectory;
      this.environment = from.environment;
      this.destroyOnJvmExit = from.destroyOnJvmExit;
    }

    public Builder timeout(Optional<Duration> value) {
      this.timeout = value;
      return this;
    }

    public Builder gracePeriod(Duration value) {
      this.gracePeriod = value;
      return this;
    }

    public Builder progressListener(ProgressListener value) {
      this.progressListener = value;
      return this;
    }

    public Builder logListener(LogListener value) {
      this.logListener = value;
      return this;
    }

    public Builder logTailSize(int value) {
      this.logTailSize = value;
      return this;
    }

    public Builder workingDirectory(Optional<Path> value) {
      this.workingDirectory = value;
      return this;
    }

    public Builder environment(Map<String, String> value) {
      this.environment = value;
      return this;
    }

    public Builder destroyOnJvmExit(boolean value) {
      this.destroyOnJvmExit = value;
      return this;
    }

    /** @throws IllegalArgumentException when the values do not make a valid ExecutionOptions */
    public ExecutionOptions build() {
      return new ExecutionOptions(timeout, gracePeriod, progressListener, logListener, logTailSize, workingDirectory, environment, destroyOnJvmExit);
    }
  }
}
