package com.metopsis.core.internal.process;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads one of the process's pipes to the end on a virtual thread, line by line. Draining both
 * pipes continuously is what keeps FFmpeg from blocking on a full pipe.
 */
final class PipeDrainer {

  private static final Logger LOG = LoggerFactory.getLogger(PipeDrainer.class);

  private final Thread thread;

  PipeDrainer(String name, InputStream stream, Consumer<String> lines) {
    this.thread = Thread.ofVirtual().name(name).unstarted(() -> drain(stream, lines));
  }

  void start() {
    thread.start();
  }

  /**
   * Waits for the pipe to reach its end. A grandchild may still hold it open after the process
   * exited, so the wait is bounded.
   */
  void await(Duration timeout, long pid) {
    try {
      if (!thread.join(timeout)) {
        LOG.warn("{} still open {} after exit of pid {}", thread.getName(), timeout, pid);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void drain(InputStream stream, Consumer<String> lines) {
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        lines.accept(line);
      }
    } catch (IOException | UncheckedIOException e) {
      // the process died and closed the pipe: nothing left to read
      LOG.trace("Stream closed: {}", e.getMessage());
    }
  }
}
