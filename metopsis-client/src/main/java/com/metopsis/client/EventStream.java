package com.metopsis.client;

import com.metopsis.api.JobEventView;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import tools.jackson.core.JacksonException;

/**
 * The server's job events ({@code GET /api/events}), with automatic resume.
 *
 * <p>A virtual thread reads the stream into a bounded queue (a slow reader slows the connection,
 * nothing is dropped here). When the connection ends, it reconnects with {@code Last-Event-ID}:
 * the server replays what was missed, or sends a {@link ServerEvent.Reset} when it cannot. After
 * {@code reconnectFor} without a connection, or on an authentication error, {@link #next} throws.
 *
 * <p>Open the stream <em>before</em> submitting or listing the jobs to follow, so nothing falls
 * between the two.
 */
public final class EventStream implements AutoCloseable {

  private static final AtomicLong STREAMS = new AtomicLong();
  static final int QUEUE = 10_000;
  private static final Duration FIRST_BACKOFF = Duration.ofMillis(250);
  private static final Duration MAX_BACKOFF = Duration.ofSeconds(5);
  /** A connection counts as healthy after this long, or once it delivered more than {@code connected}. */
  private static final Duration HEALTHY = Duration.ofSeconds(5);

  private sealed interface Item {}

  private record Delivered(ServerEvent event) implements Item {}

  private record Failed(RuntimeException error) implements Item {}

  private final MetopsisClient client;
  private final Duration reconnectFor;
  private final BlockingQueue<Item> queue;
  private final Thread reader;
  private long eventsRead; // reader thread only: events other than connected
  private volatile String lastEventId;
  private volatile InputStream body;
  private volatile boolean closed;
  private volatile RuntimeException failure;

  EventStream(MetopsisClient client, Optional<String> lastEventId, Duration reconnectFor, int queueSize) {
    this.client = client;
    this.reconnectFor = reconnectFor;
    this.queue = new LinkedBlockingQueue<>(queueSize);
    this.lastEventId = lastEventId.filter(id -> !id.isBlank()).orElse(null);
    this.reader = Thread.ofVirtual().name("metopsis-events-" + STREAMS.incrementAndGet()).start(this::run);
  }

  /**
   * The next event, or null after {@code timeout} without one.
   *
   * @throws ServerUnreachableException if reconnecting failed for {@code reconnectFor}
   * @throws ApiException if the server refused the stream (e.g. 401)
   */
  public ServerEvent next(Duration timeout) throws InterruptedException {
    Item item = queue.poll(timeout.toNanos(), TimeUnit.NANOSECONDS);
    return switch (item) {
      case null -> {
        RuntimeException error = failure; // set even when its marker did not fit in the queue
        if (error != null) {
          throw error;
        }
        yield null;
      }
      case Delivered d -> d.event();
      case Failed f -> {
        queue.offer(f); // sticky: later calls fail too
        throw f.error();
      }
    };
  }

  /** Where this stream would resume: the id of the last event read from the server. */
  public Optional<String> lastEventId() {
    return Optional.ofNullable(lastEventId);
  }

  /**
   * Connects and reads until closed. The give-up clock runs while disconnected: it starts when a
   * healthy connection ends, so a stream that ran for hours still gets {@code reconnectFor} to
   * come back. A connection that ends right after {@code connected} (a server shutting down) is
   * not healthy: it neither resets the clock nor the backoff, so such a server is not hammered.
   */
  private void run() {
    long disconnectedSince = System.nanoTime();
    Duration backoff = FIRST_BACKOFF;
    while (!closed) {
      long connectedAt = 0;
      long eventsAtConnect = 0;
      String reason = "connection closed by the server";
      Throwable cause = null;
      try {
        HttpResponse<InputStream> response = client.http().send(client.eventsRequest(Optional.ofNullable(lastEventId)), HttpResponse.BodyHandlers.ofInputStream());
        body = response.body();
        if (response.statusCode() != 200) {
          String text;
          try (InputStream in = response.body()) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
          }
          ApiException error = client.problem(response.statusCode(), text);
          if (response.statusCode() < 500) {
            fail(error); // authentication, a wrong URL, a redirect: retrying will not help
            return;
          }
          throw new IOException(error.getMessage());
        }
        connectedAt = System.nanoTime();
        eventsAtConnect = eventsRead;
        read(response.body());
      } catch (IOException e) {
        if (closed) {
          return;
        }
        reason = Objects.requireNonNullElse(e.getMessage(), e.toString());
        cause = e;
      } catch (InterruptedException e) {
        return; // close()
      } catch (RuntimeException e) {
        fail(e);
        return;
      }
      if (connectedAt != 0 && (eventsRead > eventsAtConnect || Duration.ofNanos(System.nanoTime() - connectedAt).compareTo(HEALTHY) >= 0)) {
        disconnectedSince = System.nanoTime();
        backoff = FIRST_BACKOFF;
      }
      if (Duration.ofNanos(System.nanoTime() - disconnectedSince).compareTo(reconnectFor) > 0) {
        fail(new ServerUnreachableException(client.server(), "event stream lost: " + reason, cause));
        return;
      }
      try {
        Thread.sleep(backoff);
      } catch (InterruptedException e) {
        return;
      }
      backoff = backoff.multipliedBy(2).compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : backoff.multipliedBy(2);
    }
  }

  /** Server-sent events: fields until a blank line, comments start with ':'. */
  private void read(InputStream in) throws IOException, InterruptedException {
    try (BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String id = null;
      String name = "message";
      StringBuilder data = new StringBuilder();
      String line;
      while ((line = lines.readLine()) != null) {
        if (line.isEmpty()) {
          if (!data.isEmpty()) {
            dispatch(id, name, data.toString());
          }
          id = null;
          name = "message";
          data.setLength(0);
        } else if (!line.startsWith(":")) {
          int colon = line.indexOf(':');
          String field = colon < 0 ? line : line.substring(0, colon);
          String value = colon < 0 ? "" : line.substring(colon + 1);
          if (value.startsWith(" ")) {
            value = value.substring(1);
          }
          switch (field) {
            case "id" -> id = value;
            case "event" -> name = value;
            case "data" -> data.append(data.isEmpty() ? "" : "\n").append(value);
            default -> {} // "retry" and unknown fields: the reconnect policy is ours
          }
        }
      }
    }
  }

  private void dispatch(String id, String name, String data) throws InterruptedException {
    if (id == null) {
      return;
    }
    ServerEvent event;
    if (name.equals("connected")) {
      event = new ServerEvent.Connected(id);
    } else if (name.equals("reset")) {
      event = new ServerEvent.Reset(id);
    } else if (name.startsWith("job-")) {
      try {
        event = new ServerEvent.Job(id, client.json().readValue(data, JobEventView.class));
      } catch (JacksonException e) {
        throw new ServerUnreachableException(client.server(), "unexpected event (" + e.getOriginalMessage() + ")", e);
      }
    } else {
      return; // a newer server's event type
    }
    lastEventId = id;
    if (!(event instanceof ServerEvent.Connected)) {
      eventsRead++;
    }
    queue.put(new Delivered(event));
  }

  /** Delivered after every queued event; also on every later {@link #next} call. */
  private void fail(RuntimeException error) {
    failure = error;
    queue.offer(new Failed(error)); // if full, next() finds the error once the queue is drained
  }

  /** Ends the stream and its reader thread. */
  @Override
  public void close() {
    if (closed) {
      return;
    }
    closed = true;
    client.forget(this);
    InputStream in = body;
    if (in != null) {
      try {
        in.close();
      } catch (IOException ignored) {
        // closing only to unblock the reader
      }
    }
    reader.interrupt();
  }

  Thread reader() {
    return reader;
  }

  int queued() {
    return queue.size();
  }
}
