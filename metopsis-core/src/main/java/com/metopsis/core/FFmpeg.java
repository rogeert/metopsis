package com.metopsis.core;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.execution.Execution;
import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.ExecutionResult;
import com.metopsis.core.internal.process.ProcessExecution;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Entry point for running FFmpeg commands. Stateless and thread-safe; share one instance.
 *
 * <pre>{@code
 * FFmpeg ffmpeg = FFmpeg.of(FFmpegBinary.locate());
 * ExecutionResult result = ffmpeg.run(command, ExecutionOptions.defaults()
 *     .withTimeout(Duration.ofHours(2))
 *     .onProgress(p -> log.info("{}%", p.percentOf(total))));
 * }</pre>
 */
public final class FFmpeg {

  /** Owned by the runner: a machine-readable progress stream on stdout, no stats on stderr. */
  private static final List<String> PROGRESS_ARGUMENTS = List.of("-nostats", "-progress", "pipe:1");

  private final FFmpegBinary binary;

  private FFmpeg(FFmpegBinary binary) {
    this.binary = Objects.requireNonNull(binary, "binary");
  }

  public static FFmpeg of(FFmpegBinary binary) {
    return new FFmpeg(binary);
  }

  public FFmpegBinary binary() {
    return binary;
  }

  /** The exact argument vector that {@link #start} executes. */
  public List<String> commandLine(FFmpegCommand command) {
    List<String> line = new ArrayList<>();
    line.add(binary.ffmpeg().toString());
    line.addAll(PROGRESS_ARGUMENTS);
    line.addAll(command.toArguments());
    return List.copyOf(line);
  }

  /**
   * Starts FFmpeg with pre-rendered arguments (everything after the executable), e.g. a command
   * persisted with a job or written by hand in a job file.
   *
   * <p>Hand-written arguments get the same safety net as {@link FFmpegCommand}: progress
   * reporting, {@code -hide_banner}, {@code -loglevel level+info} (so errors are recognised) unless
   * a log level is given, and {@code -n} unless {@code -y} or {@code -n} is given. Without an
   * explicit choice FFmpeg asks on stdin whether to overwrite, which would hang the process.
   */
  public Execution startArguments(List<String> arguments, ExecutionOptions options) {
    if (!arguments.isEmpty() && arguments.getFirst().equals(binary.ffmpeg().toString())) {
      throw new IllegalArgumentException("Pass the arguments without the ffmpeg executable");
    }
    List<String> line = new ArrayList<>();
    line.add(binary.ffmpeg().toString());
    line.addAll(PROGRESS_ARGUMENTS);
    if (!arguments.contains("-hide_banner")) {
      line.add("-hide_banner");
    }
    if (!arguments.contains("-loglevel") && !arguments.contains("-v")) {
      line.add("-loglevel");
      line.add("level+info");
    }
    if (!arguments.contains("-y") && !arguments.contains("-n")) {
      line.add("-n");
    }
    line.addAll(arguments);
    return ProcessExecution.start(line, options, ProcessExecution.StdoutMode.PROGRESS);
  }

  /** Runs pre-rendered arguments to completion; see {@link #startArguments}. */
  public ExecutionResult runArguments(List<String> arguments, ExecutionOptions options)
      throws InterruptedException {
    try (Execution execution = startArguments(arguments, options)) {
      return execution.await();
    }
  }

  /** Starts the command and returns immediately. Close the returned handle. */
  public Execution start(FFmpegCommand command, ExecutionOptions options) {
    return ProcessExecution.start(commandLine(command), options, ProcessExecution.StdoutMode.PROGRESS);
  }

  public Execution start(FFmpegCommand command) {
    return start(command, ExecutionOptions.defaults());
  }

  /**
   * Runs the command to completion. If the calling thread is interrupted, FFmpeg is stopped before
   * the {@link InterruptedException} propagates.
   */
  public ExecutionResult run(FFmpegCommand command, ExecutionOptions options)
      throws InterruptedException {
    try (Execution execution = start(command, options)) {
      return execution.await();
    }
  }

  public ExecutionResult run(FFmpegCommand command) throws InterruptedException {
    return run(command, ExecutionOptions.defaults());
  }
}
