package com.metopsis.jobs;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns the store's change feed into {@link JobEvent}s and delivers them in order on one virtual
 * thread. The store calls {@link #onChange} under its locks, so that method only enqueues.
 */
final class EventBus implements AutoCloseable {

  private static final Logger LOG = LoggerFactory.getLogger(EventBus.class);

  private record Change(Optional<Job> before, Job after) {}

  private static final Change POISON = new Change(Optional.empty(), null);

  private final List<JobEventListener> listeners = new CopyOnWriteArrayList<>();
  private final LinkedBlockingQueue<Change> queue = new LinkedBlockingQueue<>();
  private final AtomicBoolean failureReported = new AtomicBoolean();
  private final Consumer<Job> terminalHook;
  private final Thread dispatcher;

  EventBus(Consumer<Job> terminalHook) {
    this.terminalHook = terminalHook;
    this.dispatcher = Thread.ofVirtual().name("metopsis-events").unstarted(this::dispatch);
  }

  void start() {
    dispatcher.start();
  }

  void add(JobEventListener listener) {
    listeners.add(listener);
  }

  void remove(JobEventListener listener) {
    listeners.remove(listener);
  }

  /** Store callback: enqueue only. */
  void onChange(Optional<Job> before, Job after) {
    queue.add(new Change(before, after));
  }

  private void dispatch() {
    try {
      while (true) {
        Change change = queue.take();
        if (change == POISON) {
          return;
        }
        Optional<JobEvent> event = JobEvent.fromChange(change.before(), change.after());
        if (event.isEmpty()) {
          continue;
        }
        if (change.after().status().isTerminal()) {
          terminalHook.accept(change.after());
        }
        deliver(event.get());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void deliver(JobEvent event) {
    for (JobEventListener listener : listeners) {
      try {
        listener.onEvent(event);
      } catch (RuntimeException e) {
        if (failureReported.compareAndSet(false, true)) {
          LOG.warn("Job event listener failed; further failures are logged at DEBUG", e);
        } else {
          LOG.debug("Job event listener failed: {}", e.toString());
        }
      }
    }
  }

  /** Delivers what is queued, then stops. */
  @Override
  public void close() {
    queue.add(POISON);
    try {
      dispatcher.join(Duration.ofSeconds(10));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
