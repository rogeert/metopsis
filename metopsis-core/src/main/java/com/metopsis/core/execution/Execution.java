package com.metopsis.core.execution;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * A handle on a running FFmpeg process.
 *
 * <p>Closing the handle stops the process if it is still running and waits for it to exit, so
 * {@code try-with-resources} guarantees that no FFmpeg process outlives the block:
 *
 * <pre>{@code
 * try (Execution execution = ffmpeg.start(command, options)) {
 *   ExecutionResult result = execution.await();
 * }
 * }</pre>
 */
public interface Execution extends AutoCloseable {

  long pid();

  /** The full command line, executable first. */
  List<String> commandLine();

  boolean isAlive();

  /** The most recent progress report, if any arrived yet. */
  Optional<Progress> lastProgress();

  /**
   * Requests a graceful stop and returns immediately. Escalation: {@code q} on stdin (FFmpeg
   * finalizes the output), then SIGTERM after the grace period, then a forced kill of the process
   * and its descendants. Idempotent; no effect once the process has exited.
   */
  void cancel();

  /** Completes when the process has exited and its output has been fully drained. */
  CompletableFuture<ExecutionResult> onExit();

  /**
   * Blocks until the process exits. If the calling thread is interrupted, the process is cancelled
   * (an interrupted caller no longer wants the result) and the interrupt is propagated.
   */
  ExecutionResult await() throws InterruptedException;

  /** Cancels if still running and waits for exit. Never throws. */
  @Override
  void close();
}
