package com.metopsis.server.events;

import com.metopsis.server.api.view.JobEventView;
import com.metopsis.engine.JobEvent;
import com.metopsis.server.api.JobViews;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Fans job events out to SSE clients, with resume.
 *
 * <p>Every event gets a sequence number and goes into a ring buffer. A client that reconnects with
 * {@code Last-Event-ID} gets the events it missed from the buffer, or a {@link Item.Reset} when they
 * are gone (buffer overrun, or the id is from another server instance: ids are {@code
 * <instance>-<sequence>}).
 *
 * <p>{@link #publish} runs on the engine's event thread and never blocks: each subscriber has its
 * own bounded queue, drained by its own (virtual) thread. A subscriber whose queue overflows gets
 * what is already queued, then {@link Item.Closed}; its client reconnects and resumes from the
 * buffer. A backlog larger than a subscriber's queue is answered with a reset rather than replayed,
 * or the client would overflow, reconnect and overflow again forever. Subscribing replays and
 * registers under the same lock as publishing, so a resumed client sees no gap and no duplicate.
 */
public final class JobEventHub implements AutoCloseable {

  /** What a subscriber receives. */
  public sealed interface Item {

    /** First item of every subscription: the id to resume from if nothing else arrives. */
    record Connected(String id) implements Item {}

    record Event(String id, JobEventView view) implements Item {}

    /** Events since the client's {@code Last-Event-ID} are gone; refetch the jobs. */
    record Reset(String id) implements Item {}

    /** The subscription ended (overflow or shutdown); the client should reconnect. */
    record Closed() implements Item {}
  }

  private final JobViews views;
  private final int bufferSize;
  private final int subscriberQueue;
  private final String instance;
  private final ArrayDeque<Item.Event> buffer = new ArrayDeque<>();
  private final Set<Subscription> subscribers = new LinkedHashSet<>();
  private long sequence;
  private boolean closed;

  public JobEventHub(JobViews views, int bufferSize, int subscriberQueue) {
    this(views, bufferSize, subscriberQueue, Long.toString(System.currentTimeMillis(), 36));
  }

  JobEventHub(JobViews views, int bufferSize, int subscriberQueue, String instance) {
    if (bufferSize < 1 || subscriberQueue < 1) {
      throw new IllegalArgumentException("bufferSize and subscriberQueue must be positive");
    }
    this.views = views;
    this.bufferSize = bufferSize;
    this.subscriberQueue = subscriberQueue;
    this.instance = instance;
  }

  /** Engine listener. */
  public void publish(JobEvent event) {
    synchronized (this) {
      if (closed) {
        return;
      }
      long seq = ++sequence;
      Item.Event item = new Item.Event(id(seq), views.event(seq, event));
      buffer.addLast(item);
      if (buffer.size() > bufferSize) {
        buffer.removeFirst();
      }
      subscribers.removeIf(s -> !s.offer(item));
    }
  }

  /**
   * @param lastEventId the client's {@code Last-Event-ID}, if it is resuming
   */
  public synchronized Subscription subscribe(Optional<String> lastEventId) {
    Subscription s = new Subscription(subscriberQueue);
    Optional<String> resume = lastEventId.filter(id -> !id.isBlank());
    if (closed) {
      s.queue.add(new Item.Connected(id(sequence)));
      s.queue.add(new Item.Closed());
      return s;
    }
    if (resume.isEmpty()) {
      s.queue.add(new Item.Connected(id(sequence)));
    } else if (canResume(resume.get())) {
      // the client's own position: if it drops during the replay, it resumes from there again
      s.queue.add(new Item.Connected(resume.get()));
      replay(s, sequenceOf(resume.get()).orElseThrow());
    } else {
      s.queue.add(new Item.Connected(resume.get()));
      s.queue.add(new Item.Reset(id(sequence)));
    }
    subscribers.add(s);
    return s;
  }

  private boolean canResume(String lastEventId) {
    Optional<Long> last = sequenceOf(lastEventId);
    long oldestAvailable = buffer.isEmpty() ? sequence + 1 : sequenceOf(buffer.getFirst().id()).orElseThrow();
    return last.isPresent()
        && last.get() <= sequence
        && last.get() >= oldestAvailable - 1
        && sequence - last.get() <= subscriberQueue;
  }

  private void replay(Subscription s, long last) {
    for (Item.Event e : buffer) {
      if (sequenceOf(e.id()).orElseThrow() > last) {
        s.offer(e); // fits: canResume bounded the backlog by the queue size
      }
    }
  }

  /** The sequence if {@code id} was issued by this instance. */
  private Optional<Long> sequenceOf(String id) {
    int dash = id.lastIndexOf('-');
    if (dash < 0 || !id.substring(0, dash).equals(instance)) {
      return Optional.empty();
    }
    try {
      return Optional.of(Long.parseLong(id.substring(dash + 1)));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  private String id(long seq) {
    return instance + "-" + seq;
  }

  synchronized int subscriberCount() {
    return subscribers.size();
  }

  /** Ends every subscription; later publishes are ignored. */
  @Override
  public synchronized void close() {
    closed = true;
    subscribers.forEach(Subscription::end);
    subscribers.clear();
  }

  /** One client's queue. Close it when the client goes away. */
  public final class Subscription implements AutoCloseable {

    private final BlockingQueue<Item> queue;
    private volatile boolean ended;

    private Subscription(int capacity) {
      // +2: room for Connected/Reset and for the final Closed
      this.queue = new LinkedBlockingQueue<>(capacity + 2);
    }

    /** The next item, or null after {@code timeout} of silence (time for a heartbeat). */
    public Item next(Duration timeout) throws InterruptedException {
      return queue.poll(timeout.toNanos(), TimeUnit.NANOSECONDS);
    }

    /**
     * False when the subscription is (now) over: overflowed or ended. One slot always stays free,
     * so {@link Item.Closed} fits behind whatever the client has not read yet.
     */
    private boolean offer(Item item) {
      if (ended) {
        return false;
      }
      if (queue.remainingCapacity() <= 1) {
        end();
        return false;
      }
      queue.add(item);
      return true;
    }

    private void end() {
      if (!ended) {
        ended = true;
        queue.offer(new Item.Closed());
      }
    }

    /** Also wakes the stream thread waiting in {@link #next}: it ends now, not at the next heartbeat. */
    @Override
    public void close() {
      synchronized (JobEventHub.this) {
        subscribers.remove(this);
        end();
      }
    }
  }
}
