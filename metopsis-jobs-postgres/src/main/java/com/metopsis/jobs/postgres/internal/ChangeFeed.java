package com.metopsis.jobs.postgres.internal;

import com.metopsis.jobs.Job;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns {@code NOTIFY metopsis_job, '<id>:<version>'} into job changes: one virtual thread holds a
 * connection that {@code LISTEN}s, re-reads the rows named by a batch of notifications and hands them
 * on. Notifications only say "this job changed", so bursts coalesce and a missed notification
 * costs nothing as long as the row is re-read.
 *
 * <p>The table is never polled. {@code getNotifications(timeout)} blocks until something arrives; its
 * timeout only lets the thread check the connection is alive. When the connection dies, the feed
 * reconnects with backoff, listens again, and only then re-reads every row written since the last one
 * it saw (minus a margin), so changes made during the outage are not lost; the consumer's version
 * gate drops the duplicates.
 */
public final class ChangeFeed implements AutoCloseable {

  private static final Logger LOG = LoggerFactory.getLogger(ChangeFeed.class);
  private static final String CHANNEL = "metopsis_job";
  private static final Duration FIRST_CONNECT_WAIT = Duration.ofSeconds(10);
  private static final Duration CLOSE_WAIT = Duration.ofSeconds(10);

  private final DataSource dataSource;
  private final String applicationName;
  private final Duration resyncMargin;
  private final Duration feedCheck;
  private final Duration maxBackoff;
  private final JobRows rows;
  private final Consumer<Job> seed;
  private final Consumer<Job> deliver;

  private final CountDownLatch firstAttempt = new CountDownLatch(1);
  private volatile boolean closing;
  private volatile boolean connected;
  private volatile Connection current;
  /** Since when no live connection exists; null while connected. Starts at construction. */
  private volatile Instant disconnectedSince = Instant.now();
  private volatile Thread thread;
  /** Database clock of the newest row seen; written by the feed thread only. */
  private Instant watermark;
  /** Whether the unfinished jobs were loaded once; feed thread only. */
  private boolean seeded;
  /** An earlier attempt failed before the first load: that load is delivered, not just remembered. */
  private boolean seedDelivers;

  /**
   * @param seed receives the unfinished jobs present when the feed first starts (not events)
   * @param deliver receives every job read after a notification or a resync, newest read last
   */
  public ChangeFeed(
      DataSource dataSource,
      String applicationName,
      Duration resyncMargin,
      Duration feedCheck,
      Duration maxBackoff,
      JobRows rows,
      Consumer<Job> seed,
      Consumer<Job> deliver) {
    this.dataSource = dataSource;
    this.applicationName = applicationName;
    this.resyncMargin = resyncMargin;
    this.feedCheck = feedCheck;
    this.maxBackoff = maxBackoff;
    this.rows = rows;
    this.seed = seed;
    this.deliver = deliver;
  }

  /**
   * Starts the feed thread and waits for its first connection attempt, so a subscriber registered
   * after this returns misses nothing written after it. If the database is unreachable the feed keeps
   * retrying in the background.
   */
  public void start() throws InterruptedException {
    thread = Thread.ofVirtual().name(applicationName).start(this::run);
    if (!firstAttempt.await(FIRST_CONNECT_WAIT.toMillis(), TimeUnit.MILLISECONDS)) {
      LOG.warn("Change feed {} has not connected after {}; it keeps trying", applicationName, FIRST_CONNECT_WAIT);
    }
  }

  public boolean isConnected() {
    return connected && !closing;
  }

  /** Since when the feed has had no live connection, empty while connected. */
  public java.util.Optional<Instant> disconnectedSince() {
    return java.util.Optional.ofNullable(disconnectedSince);
  }

  /** Stops the thread and releases its connection; returns after the thread ended. */
  @Override
  public void close() {
    closing = true;
    Thread t = thread;
    if (t == null) {
      return;
    }
    t.interrupt();
    Connection c = current;
    if (c != null) {
      try {
        // a blocked read cannot be cancelled by close(); abort drops the socket
        c.abort(Runnable::run);
      } catch (SQLException | RuntimeException e) {
        LOG.debug("Aborting the change feed connection failed", e);
      }
    }
    try {
      t.join(CLOSE_WAIT.toMillis());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    if (t.isAlive()) {
      LOG.warn("Change feed {} did not stop within {}", applicationName, CLOSE_WAIT);
    }
  }

  // ---- the feed thread -------------------------------------------------------------------------

  private void run() {
    long backoffMillis = 250;
    while (!closing) {
      Connection connection = null;
      try {
        connection = dataSource.getConnection();
        current = connection;
        listenAndCatchUp(connection);
        connected = true;
        disconnectedSince = null;
        firstAttempt.countDown();
        backoffMillis = 250;
        LOG.info("Change feed {} connected", applicationName);
        receive(connection);
      } catch (SQLException | RuntimeException e) {
        if (!seeded) {
          seedDelivers = true;
        }
        if (!closing) {
          LOG.warn("Change feed {} lost: {}; reconnecting in {} ms", applicationName, e.getMessage(), backoffMillis);
        }
      } finally {
        connected = false;
        if (disconnectedSince == null) {
          disconnectedSince = Instant.now();
        }
        current = null;
        if (connection != null) {
          evict(connection);
        }
        firstAttempt.countDown();
      }
      if (closing) {
        return;
      }
      try {
        Thread.sleep(backoffMillis);
      } catch (InterruptedException e) {
        if (closing) {
          return;
        }
        Thread.currentThread().interrupt();
        return;
      }
      backoffMillis = Math.min(backoffMillis * 2, maxBackoff.toMillis());
    }
  }

  /**
   * Drops the connection instead of returning it to the pool: it still listens (and buffers every
   * notification) and carries this feed's application name, which operators and tests terminate by.
   */
  private static void evict(Connection connection) {
    try {
      connection.abort(Runnable::run);
    } catch (SQLException | RuntimeException e) {
      LOG.debug("Aborting the change feed connection failed", e);
      try {
        connection.close();
      } catch (SQLException | RuntimeException ignored) {
        LOG.debug("Closing the change feed connection failed", ignored);
      }
    }
  }

  private void listenAndCatchUp(Connection connection) throws SQLException {
    connection.setAutoCommit(true);
    connection.setClientInfo("ApplicationName", applicationName);
    try (Statement listen = connection.createStatement()) {
      // listen first: whatever happens between here and the re-read arrives as a notification too
      listen.execute("LISTEN " + CHANNEL);
    }
    if (!seeded) {
      watermark = databaseClock(connection);
      // after a failed start the load is delivered: changes made since the store started count
      readInto(connection, JobRows.SELECT + " WHERE status IN " + JobRows.ACTIVE_STATUSES, null, seedDelivers ? deliver : seed);
      seeded = true;
    } else {
      OffsetDateTime from = JobRows.toOffset(watermark.minus(resyncMargin));
      readInto(
          connection, JobRows.SELECT + " WHERE changed_at >= ? ORDER BY changed_at", ps -> ps.setObject(1, from), deliver);
    }
  }

  private void receive(Connection connection) throws SQLException {
    PGConnection pg = connection.unwrap(PGConnection.class);
    while (!closing) {
      PGNotification[] notifications = pg.getNotifications((int) feedCheck.toMillis());
      if (closing) {
        return;
      }
      if (notifications == null || notifications.length == 0) {
        if (!connection.isValid(5)) {
          throw new SQLException("connection is no longer valid");
        }
        continue;
      }
      Set<UUID> ids = new LinkedHashSet<>();
      for (PGNotification n : notifications) {
        parseId(n.getParameter()).ifPresent(ids::add);
      }
      if (!ids.isEmpty()) {
        UUID[] array = ids.toArray(UUID[]::new);
        readInto(
            connection,
            JobRows.SELECT + " WHERE id = ANY(?)",
            ps -> ps.setArray(1, connection.createArrayOf("uuid", array)),
            deliver);
      }
    }
  }

  private static java.util.Optional<UUID> parseId(String payload) {
    int colon = payload == null ? -1 : payload.indexOf(':');
    if (colon < 0) {
      return java.util.Optional.empty();
    }
    try {
      return java.util.Optional.of(UUID.fromString(payload.substring(0, colon)));
    } catch (IllegalArgumentException e) {
      LOG.warn("Ignoring a malformed job notification: {}", payload);
      return java.util.Optional.empty();
    }
  }

  @FunctionalInterface
  private interface Binder {
    void bind(PreparedStatement ps) throws SQLException;
  }

  private void readInto(Connection connection, String sql, Binder binder, Consumer<Job> sink) throws SQLException {
    try (PreparedStatement ps = connection.prepareStatement(sql)) {
      if (binder != null) {
        binder.bind(ps);
      }
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          // advance first: a row that cannot be read must not be re-read by every resync
          Instant changedAt = JobRows.changedAt(rs);
          if (watermark == null || changedAt.isAfter(watermark)) {
            watermark = changedAt;
          }
          rows.readOrSkip(rs).ifPresent(sink);
        }
      }
    }
  }

  private static Instant databaseClock(Connection connection) throws SQLException {
    try (Statement st = connection.createStatement();
        ResultSet rs = st.executeQuery("SELECT clock_timestamp()")) {
      rs.next();
      return rs.getObject(1, OffsetDateTime.class).toInstant();
    }
  }
}
