package com.metopsis.engine;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fans events and log lines out to listeners, one ordered queue and one virtual thread per
 * listener. Publishing only enqueues, so it is safe under the job table's lock and from FFmpeg's
 * pipe-draining threads.
 */
final class EventPublisher {

  private static final Logger LOG = LoggerFactory.getLogger(EventPublisher.class);
  private static final int BACKLOG_WARNING = 10_000;

  private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();

  Subscription subscribe(JobListener listener) {
    Subscriber subscriber = new Subscriber(listener);
    subscribers.add(subscriber);
    return () -> {
      if (subscribers.remove(subscriber)) {
        subscriber.stop();
      }
    };
  }

  void publish(JobEvent event) {
    subscribers.forEach(s -> s.offer(l -> l.onEvent(event)));
  }

  void publishLog(JobId job, JobLogLine line) {
    subscribers.forEach(s -> s.offer(l -> l.onLog(job, line)));
  }

  /** Delivers everything queued, waiting up to {@code timeout} in total, then stops. */
  void close(Duration timeout) {
    long deadline = System.nanoTime() + timeout.toNanos();
    List<Subscriber> all = List.copyOf(subscribers);
    subscribers.clear();
    all.forEach(Subscriber::stop);
    for (Subscriber s : all) {
      s.awaitStopped(Duration.ofNanos(Math.max(0, deadline - System.nanoTime())));
    }
  }

  /** One listener's queue and thread. */
  private static final class Subscriber {

    private static final Consumer<JobListener> STOP = l -> {};

    private final JobListener listener;
    private final LinkedBlockingQueue<Consumer<JobListener>> queue = new LinkedBlockingQueue<>();
    private final AtomicBoolean failureReported = new AtomicBoolean();
    private final AtomicBoolean backlogReported = new AtomicBoolean();
    private final Thread thread;

    Subscriber(JobListener listener) {
      this.listener = listener;
      this.thread = Thread.ofVirtual().name("metopsis-listener").start(this::deliverLoop);
    }

    void offer(Consumer<JobListener> delivery) {
      queue.add(delivery);
      if (queue.size() > BACKLOG_WARNING && backlogReported.compareAndSet(false, true)) {
        LOG.warn("Job listener {} is more than {} deliveries behind", listener, BACKLOG_WARNING);
      }
    }

    void stop() {
      queue.add(STOP);
    }

    void awaitStopped(Duration timeout) {
      try {
        if (!thread.join(timeout)) {
          LOG.warn("Job listener {} did not drain its queue in time; {} deliveries dropped", listener, queue.size());
          thread.interrupt();
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }

    private void deliverLoop() {
      try {
        while (true) {
          Consumer<JobListener> delivery = queue.take();
          if (delivery == STOP) {
            return;
          }
          deliver(delivery);
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }

    private void deliver(Consumer<JobListener> delivery) {
      try {
        delivery.accept(listener);
      } catch (RuntimeException e) {
        if (failureReported.compareAndSet(false, true)) {
          LOG.warn("Job listener {} failed; further failures are logged at DEBUG", listener, e);
        } else {
          LOG.debug("Job listener {} failed: {}", listener, e.toString());
        }
      }
    }
  }
}
