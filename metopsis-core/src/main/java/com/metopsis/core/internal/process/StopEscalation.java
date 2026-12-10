package com.metopsis.core.internal.process;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Stops FFmpeg the only safe way: {@code q} on stdin (it stops reading input, flushes the encoders
 * and finalizes the outputs, e.g. the MP4 {@code moov}), then SIGTERM, then a forced kill of the
 * whole process tree, each step after the grace period. {@code Process.destroy()} first would
 * leave truncated files.
 */
final class StopEscalation {

  private static final Logger LOG = LoggerFactory.getLogger(StopEscalation.class);

  private final Process process;
  private final Duration grace;

  StopEscalation(Process process, Duration grace) {
    this.process = process;
    this.grace = grace;
  }

  /** Escalates on its own virtual thread; returns at once. */
  void start() {
    Thread.ofVirtual().name("metopsis-" + process.pid() + "-stop").start(this::escalate);
  }

  /** Skips the grace periods: the caller wants out now. */
  void killTree() {
    process.descendants().forEach(ProcessHandle::destroyForcibly);
    process.destroyForcibly();
  }

  /** Gives the process EOF on stdin: for processes that are never sent {@code q}. */
  void closeStdin() {
    try {
      process.getOutputStream().close();
    } catch (IOException e) {
      LOG.trace("Could not close stdin of pid {}", process.pid());
    }
  }

  private void escalate() {
    requestQuit();
    if (waitForExit()) {
      return;
    }
    LOG.warn("pid {} did not stop within {} after 'q'; sending SIGTERM", process.pid(), grace);
    process.destroy();
    if (waitForExit()) {
      return;
    }
    LOG.warn("pid {} ignored SIGTERM; killing process tree", process.pid());
    killTree();
  }

  private void requestQuit() {
    try {
      OutputStream stdin = process.getOutputStream();
      stdin.write('q');
      stdin.flush();
      stdin.close();
    } catch (IOException e) {
      LOG.trace("Could not send 'q' to pid {} (stdin closed)", process.pid());
    }
  }

  private boolean waitForExit() {
    try {
      return process.waitFor(grace.toNanos(), TimeUnit.NANOSECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      killTree();
      return true;
    }
  }
}
