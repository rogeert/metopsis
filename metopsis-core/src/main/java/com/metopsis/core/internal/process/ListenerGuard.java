package com.metopsis.core.internal.process;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs caller-supplied listeners on the pipe-draining threads. A broken listener must neither stall
 * FFmpeg nor flood the log: its failure is warned about once, then logged at DEBUG.
 */
final class ListenerGuard {

  private static final Logger LOG = LoggerFactory.getLogger(ListenerGuard.class);

  private final long pid;
  private volatile boolean reported;

  ListenerGuard(long pid) {
    this.pid = pid;
  }

  void run(String kind, Runnable listener) {
    try {
      listener.run();
    } catch (RuntimeException e) {
      if (!reported) {
        reported = true;
        LOG.warn("{} listener failed for pid {}; further listener failures are logged at DEBUG", kind, pid, e);
      } else {
        LOG.debug("{} listener failed again for pid {}: {}", kind, pid, e.toString());
      }
    }
  }
}
