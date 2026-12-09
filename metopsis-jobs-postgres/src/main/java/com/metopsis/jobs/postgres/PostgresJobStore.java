package com.metopsis.jobs.postgres;

import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobQuery;
import com.metopsis.jobs.postgres.internal.ChangeFeed;
import com.metopsis.jobs.postgres.internal.JobRows;
import com.metopsis.jobs.postgres.internal.VersionGate;
import com.metopsis.jobs.spec.codec.PayloadCodec;
import com.metopsis.jobs.store.ClaimRequest;
import com.metopsis.jobs.store.JobChangeListener;
import com.metopsis.jobs.store.JobStore;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A {@link JobStore} in PostgreSQL, shared by any number of workers (JVMs, each with its own
 * instance). The schema must exist: apply {@link PostgresSchema#MIGRATIONS} first.
 *
 * <ul>
 *   <li>Writes are compare-and-set on {@code version}. Each is one short autocommit statement
 *       (the claim is a short transaction: a locking select and its update), which is what bounds
 *       the change feed's resync margin.
 *   <li>{@link #claim} uses {@code FOR UPDATE SKIP LOCKED}: concurrent workers never block each other
 *       and never take the same job. Ordering equals {@link Job#effectivePriority}.
 *   <li>A trigger {@code NOTIFY}s on every write and each store listens on a dedicated connection, so
 *       {@link #subscribe subscribers} see the writes of all workers. Changes of one job arrive in
 *       version order; a burst may be coalesced (version 3, then 5).
 * </ul>
 *
 * Rows this version cannot decode (a task type it does not know, written by a newer node during a
 * rolling upgrade) are skipped with one warning per job: they are not listed, not claimed and not
 * delivered to subscribers, and they do not block anything else. A page of {@link #query} can
 * therefore hold fewer jobs than its limit.
 *
 * <p>Purging ({@link #deleteFinishedBefore}) and {@link #insertAll} serialize on the jobs a batch depends
 * on (shared lock versus the purge's row lock), so a job is not purged under a dependent being
 * inserted; a dependency that is purged just before is handled by the engine (the dependent is
 * skipped as "no longer exists").
 *
 * <p>Timestamps have microsecond precision; use a clock that ticks in microseconds (the engine's
 * default does) so what is read equals what was written.
 *
 * <p>The store holds one pooled connection for the change feed: size the pool accordingly, and do not
 * put PgBouncer in transaction mode between the feed and the database ({@code LISTEN} needs a
 * session). {@link #close()} stops the feed thread; the data source is the caller's.
 */
public final class PostgresJobStore implements JobStore, AutoCloseable {

  private static final Logger LOG = LoggerFactory.getLogger(PostgresJobStore.class);
  private static final String DUPLICATE_KEY = "23505";
  /** Rows per INSERT statement: 30 parameters each, far below the protocol's 65535. */
  private static final int INSERT_CHUNK = 1000;
  private static final int FINISHED_REMEMBERED = 10_000;
  private static final int MAX_UNDECODABLE_PER_CLAIM = 50;

  private final DataSource dataSource;
  private final JobRows rows;
  private final VersionGate gate = new VersionGate(FINISHED_REMEMBERED);
  private final List<JobChangeListener> listeners = new CopyOnWriteArrayList<>();
  private final ChangeFeed feed;

  private PostgresJobStore(DataSource dataSource, PayloadCodec codec, PostgresStoreOptions options) {
    this.dataSource = dataSource;
    this.rows = new JobRows(codec);
    this.feed =
        new ChangeFeed(
            dataSource,
            "metopsis-feed-" + options.workerId(),
            options.resyncMargin(),
            options.feedCheck(),
            options.maxReconnectBackoff(),
            rows,
            gate::seed,
            this::publish);
  }

  /**
   * Opens the store and starts its change feed, returning once the feed has made its first
   * connection attempt: a subscriber registered afterwards sees every later write of any worker.
   *
   * @throws InterruptedException if interrupted while waiting for the feed
   */
  public static PostgresJobStore start(DataSource dataSource, PayloadCodec codec, PostgresStoreOptions options)
      throws InterruptedException {
    Objects.requireNonNull(dataSource, "dataSource");
    Objects.requireNonNull(options, "options");
    PostgresJobStore store = new PostgresJobStore(dataSource, codec, options);
    try {
      store.feed.start();
    } catch (InterruptedException e) {
      store.feed.close();
      throw e;
    }
    return store;
  }

  /** Whether the change feed holds a live connection: remote changes are visible only then. */
  public boolean isChangeFeedConnected() {
    return feed.isConnected();
  }

  /** Since when the change feed has had no live connection; empty while it is connected. */
  public Optional<Instant> changeFeedDisconnectedSince() {
    return feed.disconnectedSince();
  }

  @Override
  public void close() {
    feed.close();
  }

  // ---- JobStore --------------------------------------------------------------------------------

  @Override
  public void insertAll(List<Job> jobs) {
    if (jobs.isEmpty()) {
      return;
    }
    try (Connection c = dataSource.getConnection()) {
      c.setAutoCommit(false);
      try {
        lockDependencies(c, jobs);
        for (int from = 0; from < jobs.size(); from += INSERT_CHUNK) {
          List<Job> chunk = jobs.subList(from, Math.min(jobs.size(), from + INSERT_CHUNK));
          try (PreparedStatement ps = c.prepareStatement(JobRows.insertSql(chunk.size()))) {
            int index = 1;
            for (Job job : chunk) {
              index = rows.bindInsert(c, ps, index, job);
            }
            ps.executeUpdate();
          }
        }
        c.commit();
      } catch (SQLException | RuntimeException e) {
        rollbackQuietly(c);
        throw e;
      }
    } catch (SQLException e) {
      if (DUPLICATE_KEY.equals(e.getSQLState())) {
        throw new IllegalArgumentException("A job of this batch already exists: " + e.getMessage(), e);
      }
      throw new PostgresStoreException("Inserting " + jobs.size() + " jobs failed", e);
    }
    jobs.forEach(this::publish);
  }

  @Override
  public Optional<Job> find(JobId id) {
    return queryJobs(JobRows.SELECT + " WHERE id = ?", (c, ps, i) -> ps.setObject(i, id.value()), "Reading job " + id).stream()
        .findFirst();
  }

  @Override
  public List<Job> query(JobQuery query) {
    StringBuilder sql = new StringBuilder(JobRows.SELECT);
    List<Binder> binders = new ArrayList<>();
    List<String> where = new ArrayList<>();
    if (!query.statuses().isEmpty()) {
      where.add("status = ANY(?)");
      String[] names = query.statuses().stream().map(Enum::name).toArray(String[]::new);
      binders.add((c, ps, i) -> ps.setArray(i, c.createArrayOf("text", names)));
    }
    query.group().ifPresent(g -> {
      where.add("group_name = ?");
      binders.add((c, ps, i) -> ps.setString(i, g));
    });
    if (!query.labels().isEmpty()) {
      where.add("labels @> ?::jsonb");
      String json = com.metopsis.jobs.spec.codec.JsonWriter.write(new java.util.TreeMap<>(query.labels()));
      binders.add((c, ps, i) -> ps.setString(i, json));
    }
    query.before().ifPresent(cursor -> {
      where.add("(created_at, id) < (?, ?)");
      binders.add((c, ps, i) -> ps.setObject(i, JobRows.toOffset(cursor.createdAt())));
      binders.add((c, ps, i) -> ps.setObject(i, cursor.id().value()));
    });
    if (!where.isEmpty()) {
      sql.append(" WHERE ").append(String.join(" AND ", where));
    }
    sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
    binders.add((c, ps, i) -> ps.setInt(i, query.limit()));
    return queryJobs(sql.toString(), binders, "Querying jobs");
  }

  @Override
  public boolean compareAndSet(Job expected, Job replacement) {
    if (!expected.id().equals(replacement.id())) {
      throw new IllegalArgumentException("replacement is a different job");
    }
    boolean updated;
    try (Connection c = connect();
        PreparedStatement ps = c.prepareStatement(JobRows.updateSql())) {
      rows.bindUpdate(ps, expected, replacement);
      updated = ps.executeUpdate() == 1;
    } catch (SQLException e) {
      throw new PostgresStoreException("Updating job " + expected.id() + " failed", e);
    }
    if (updated) {
      publish(replacement);
    }
    return updated;
  }

  @Override
  public Optional<Job> claim(ClaimRequest request) {
    if (request.pools().isEmpty()) {
      return Optional.empty();
    }
    long agingMillis = request.agingStep().isZero() ? 0 : Math.max(1, request.agingStep().toMillis());
    var now = JobRows.toOffset(request.now());
    Job started;
    try (Connection c = dataSource.getConnection()) {
      c.setAutoCommit(false);
      try {
        // rows this node cannot decode (a task type it does not know) stay queued for a node that
        // does; they are excluded from the pick instead of blocking every claim
        List<UUID> undecodable = new ArrayList<>();
        Job candidate = null;
        while (candidate == null && undecodable.size() < MAX_UNDECODABLE_PER_CLAIM) {
          String select =
              JobRows.SELECT
                  + " WHERE status = 'QUEUED' AND pool = ANY(?) AND (not_before IS NULL OR not_before <= ?)"
                  + (undecodable.isEmpty() ? "" : " AND id <> ALL(?)")
                  + " ORDER BY priority + CASE WHEN ?::bigint = 0 OR queued_at IS NULL THEN 0"
                  + " ELSE floor(greatest(0, extract(epoch FROM ?::timestamptz - queued_at) * 1000) / ?::bigint) END DESC,"
                  + " queued_at ASC, id LIMIT 1 FOR UPDATE SKIP LOCKED";
          try (PreparedStatement ps = c.prepareStatement(select)) {
            int i = 1;
            ps.setArray(i++, c.createArrayOf("text", request.pools().toArray(String[]::new)));
            ps.setObject(i++, now);
            if (!undecodable.isEmpty()) {
              ps.setArray(i++, c.createArrayOf("uuid", undecodable.toArray(UUID[]::new)));
            }
            ps.setLong(i++, agingMillis);
            ps.setObject(i++, now);
            ps.setLong(i, agingMillis);
            try (ResultSet rs = ps.executeQuery()) {
              if (!rs.next()) {
                c.commit();
                return Optional.empty();
              }
              UUID id = rs.getObject("id", UUID.class);
              candidate = rows.readOrSkip(rs).orElse(null);
              if (candidate == null) {
                undecodable.add(id);
              }
            }
          }
        }
        if (candidate == null) {
          c.commit();
          return Optional.empty();
        }
        started = candidate.start(request.workerId(), request.now(), request.now().plus(request.lease()));
        try (PreparedStatement ps = c.prepareStatement(JobRows.updateSql())) {
          rows.bindUpdate(ps, candidate, started);
          if (ps.executeUpdate() != 1) {
            throw new SQLException("A locked job changed under its claim: " + candidate.id());
          }
        }
        c.commit();
      } catch (SQLException | RuntimeException e) {
        rollbackQuietly(c);
        throw e;
      }
    } catch (SQLException e) {
      throw new PostgresStoreException("Claiming a job failed", e);
    }
    publish(started);
    return Optional.of(started);
  }

  @Override
  public List<Job> dependentsOf(JobId id) {
    return queryJobs(
        JobRows.SELECT + " WHERE depends_on @> ?",
        (c, ps, i) -> ps.setArray(i, c.createArrayOf("uuid", new UUID[] {id.value()})),
        "Reading dependents of " + id);
  }

  @Override
  public List<Job> expiredLeases(Instant now) {
    return queryJobs(
        JobRows.SELECT + " WHERE status = 'RUNNING' AND lease_until < ?",
        (c, ps, i) -> ps.setObject(i, JobRows.toOffset(now)),
        "Reading expired leases");
  }

  @Override
  public int deleteFinishedBefore(Instant cutoff, int limit) {
    String candidates =
        "SELECT j.id FROM metopsis_job j WHERE j.status IN " + JobRows.TERMINAL_STATUSES + " AND j.finished_at < ?"
            + " AND NOT EXISTS (SELECT 1 FROM metopsis_job d WHERE d.status IN " + JobRows.ACTIVE_STATUSES
            + " AND d.depends_on @> ARRAY[j.id])"
            + " ORDER BY j.finished_at LIMIT ? FOR UPDATE OF j SKIP LOCKED";
    String delete =
        "DELETE FROM metopsis_job j WHERE j.id = ANY(?)"
            + " AND NOT EXISTS (SELECT 1 FROM metopsis_job d WHERE d.status IN " + JobRows.ACTIVE_STATUSES
            + " AND d.depends_on @> ARRAY[j.id])";
    try (Connection c = dataSource.getConnection()) {
      c.setAutoCommit(false);
      try {
        // Two statements so a dependent inserted meanwhile is not missed: insertAll takes a shared
        // lock on the jobs it depends on, so a candidate it is using is skipped here, and one
        // committed between the two statements is seen by the second one (a fresh snapshot).
        List<UUID> ids = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(candidates)) {
          ps.setObject(1, JobRows.toOffset(cutoff));
          ps.setInt(2, limit);
          try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
              ids.add(rs.getObject(1, UUID.class));
            }
          }
        }
        int deleted = 0;
        if (!ids.isEmpty()) {
          try (PreparedStatement ps = c.prepareStatement(delete)) {
            ps.setArray(1, c.createArrayOf("uuid", ids.toArray(UUID[]::new)));
            deleted = ps.executeUpdate();
          }
        }
        c.commit();
        return deleted;
      } catch (SQLException | RuntimeException e) {
        rollbackQuietly(c);
        throw e;
      }
    } catch (SQLException e) {
      throw new PostgresStoreException("Deleting finished jobs failed", e);
    }
  }

  @Override
  public AutoCloseable subscribe(JobChangeListener listener) {
    Objects.requireNonNull(listener, "listener");
    listeners.add(listener);
    return () -> listeners.remove(listener);
  }

  // ---- internals -------------------------------------------------------------------------------

  /** Reports a change: right after a local commit and from the feed, both through the same gate. */
  private void publish(Job job) {
    gate.offer(
        job,
        (before, after) -> {
          for (JobChangeListener listener : listeners) {
            try {
              listener.onChange(before, after);
            } catch (RuntimeException e) {
              LOG.warn("A job change listener failed for {}", after.id(), e);
            }
          }
        });
  }

  @FunctionalInterface
  private interface Binder {
    void bind(Connection connection, PreparedStatement ps, int index) throws SQLException;
  }

  private List<Job> queryJobs(String sql, Binder binder, String what) {
    return queryJobs(sql, List.of(binder), what);
  }

  private List<Job> queryJobs(String sql, List<Binder> binders, String what) {
    try (Connection c = connect();
        PreparedStatement ps = c.prepareStatement(sql)) {
      int index = 1;
      for (Binder binder : binders) {
        binder.bind(c, ps, index++);
      }
      try (ResultSet rs = ps.executeQuery()) {
        List<Job> jobs = new ArrayList<>();
        while (rs.next()) {
          rows.readOrSkip(rs).ifPresent(jobs::add);
        }
        return jobs;
      }
    } catch (SQLException e) {
      throw new PostgresStoreException(what + " failed", e);
    }
  }

  /** A connection in autocommit mode: single statements must not depend on the pool's default. */
  private Connection connect() throws SQLException {
    Connection c = dataSource.getConnection();
    try {
      c.setAutoCommit(true);
    } catch (SQLException | RuntimeException e) {
      c.close();
      throw e;
    }
    return c;
  }

  /** Shared-locks the existing jobs the batch depends on, so a purge cannot delete them mid-insert. */
  private static void lockDependencies(Connection c, List<Job> jobs) throws SQLException {
    java.util.Set<UUID> inBatch = new java.util.HashSet<>();
    jobs.forEach(j -> inBatch.add(j.id().value()));
    java.util.TreeSet<UUID> dependencies = new java.util.TreeSet<>();
    for (Job job : jobs) {
      for (JobId dependency : job.dependsOn()) {
        if (!inBatch.contains(dependency.value())) {
          dependencies.add(dependency.value());
        }
      }
    }
    if (dependencies.isEmpty()) {
      return;
    }
    try (PreparedStatement ps = c.prepareStatement("SELECT id FROM metopsis_job WHERE id = ANY(?) ORDER BY id FOR SHARE")) {
      ps.setArray(1, c.createArrayOf("uuid", dependencies.toArray(UUID[]::new)));
      ps.execute();
    }
  }

  private static void rollbackQuietly(Connection c) {
    try {
      c.rollback();
    } catch (SQLException e) {
      LOG.debug("Rollback failed", e);
    }
  }
}
