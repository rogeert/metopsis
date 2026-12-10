package com.metopsis.core.internal.process;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Stops processes that are still running when the JVM shuts down. Child processes are not killed
 * with their parent on Linux; without this an aborted JVM leaves FFmpeg running and holding files
 * and hardware encoder sessions.
 *
 * <p>The shutdown hook is registered once, lazily, on first use.
 */
final class ProcessReaper {

  private static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(3);
  private static final Set<Process> LIVE = ConcurrentHashMap.newKeySet();

  private ProcessReaper() {}

  static void register(Process process) {
    Hook.ensureInstalled();
    LIVE.add(process);
  }

  static void unregister(Process process) {
    LIVE.remove(process);
  }

  private static void reapAll() {
    if (LIVE.isEmpty()) {
      return;
    }
    // SIGTERM first: FFmpeg finalizes its outputs on SIGTERM.
    LIVE.forEach(Process::destroy);
    long deadline = System.nanoTime() + SHUTDOWN_GRACE.toNanos();
    for (Process p : LIVE) {
      long remaining = deadline - System.nanoTime();
      try {
        if (remaining <= 0 || !p.waitFor(remaining, TimeUnit.NANOSECONDS)) {
          p.descendants().forEach(ProcessHandle::destroyForcibly);
          p.destroyForcibly();
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        p.destroyForcibly();
      }
    }
  }

  /** Initialization-on-demand holder: the hook is installed when this class is first touched. */
  private static final class Hook {
    static {
      Runtime.getRuntime()
          .addShutdownHook(
              Thread.ofPlatform().name("metopsis-process-reaper").unstarted(ProcessReaper::reapAll));
    }

    static void ensureInstalled() {
      // Triggers class initialization.
    }
  }
}
