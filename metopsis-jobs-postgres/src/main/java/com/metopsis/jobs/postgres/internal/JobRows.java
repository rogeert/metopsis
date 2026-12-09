package com.metopsis.jobs.postgres.internal;

import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobProgress;
import com.metopsis.jobs.JobSpec;
import com.metopsis.jobs.JobStatus;
import com.metopsis.jobs.RetryPolicy;
import com.metopsis.jobs.spec.codec.EncodedPayload;
import com.metopsis.jobs.spec.codec.JsonReader;
import com.metopsis.jobs.spec.codec.JsonWriter;
import com.metopsis.jobs.spec.codec.PayloadCodec;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Maps {@link Job}s to rows of {@code metopsis_job} and back. All column knowledge lives here.
 *
 * <p>timestamptz has microsecond precision: instants are truncated to microseconds when written, so
 * a job read back equals the job written as long as the clock ticks in microseconds (the engine's
 * default clock does). A progress with neither percent nor detail is stored as no progress.
 */
public final class JobRows {

  /** Columns in bind order of {@link #bindInsert}. */
  private static final String[] COLUMNS = {
    "id", "group_name", "name", "payload_type", "payload", "priority", "pool", "retry_max_attempts",
    "retry_initial_backoff", "retry_multiplier", "retry_max_backoff", "timeout", "labels", "start_at",
    "depends_on", "created_at", "status", "attempt", "version", "cancel_requested", "updated_at",
    "queued_at", "started_at", "finished_at", "not_before", "worker", "lease_until", "error",
    "progress_percent", "progress_detail"
  };

  /** The columns a transition changes, in bind order of {@link #bindUpdate}. */
  private static final String[] MUTABLE = {
    "status", "attempt", "version", "cancel_requested", "updated_at", "queued_at", "started_at",
    "finished_at", "not_before", "worker", "lease_until", "error", "progress_percent", "progress_detail"
  };

  /** What every read selects: the job and the database clock reading of its last write. */
  public static final String SELECT = "SELECT " + String.join(", ", COLUMNS) + ", changed_at FROM metopsis_job";

  public static final String ACTIVE_STATUSES = "('WAITING', 'QUEUED', 'RUNNING')";
  public static final String TERMINAL_STATUSES = "('SUCCEEDED', 'FAILED', 'CANCELLED', 'SKIPPED')";

  private static final Logger LOG = LoggerFactory.getLogger(JobRows.class);
  private static final int REPORTED_LIMIT = 10_000;

  private final PayloadCodec codec;
  /** Ids already warned about, so a row read again and again is reported once. */
  private final Set<UUID> reported = ConcurrentHashMap.newKeySet();

  public JobRows(PayloadCodec codec) {
    this.codec = Objects.requireNonNull(codec, "codec");
  }

  // ---- writing ---------------------------------------------------------------------------------

  /** {@code INSERT} of {@code rows} rows in one statement. */
  public static String insertSql(int rows) {
    String[] marks = new String[COLUMNS.length];
    for (int i = 0; i < COLUMNS.length; i++) {
      marks[i] = (COLUMNS[i].equals("payload") || COLUMNS[i].equals("labels")) ? "?::jsonb" : "?";
    }
    String row = "(" + String.join(", ", marks) + ")";
    return "INSERT INTO metopsis_job (" + String.join(", ", COLUMNS) + ") VALUES "
        + String.join(", ", Collections.nCopies(rows, row));
  }

  /** Parameters per row of {@link #insertSql}. */
  public static int insertColumnCount() {
    return COLUMNS.length;
  }

  /** Binds one job's insert columns starting at parameter {@code index}; returns the next free index. */
  public int bindInsert(Connection connection, PreparedStatement ps, int index, Job job) throws SQLException {
    int i = index;
    JobSpec spec = job.spec();
    EncodedPayload payload = codec.encode(spec.payload());
    ps.setObject(i++, job.id().value());
    ps.setString(i++, job.group().orElse(null));
    ps.setString(i++, spec.name());
    ps.setString(i++, payload.type());
    ps.setString(i++, payload.json());
    ps.setInt(i++, spec.priority());
    ps.setString(i++, spec.pool());
    ps.setInt(i++, spec.retry().maxAttempts());
    ps.setString(i++, spec.retry().initialBackoff().toString());
    ps.setDouble(i++, spec.retry().multiplier());
    ps.setString(i++, spec.retry().maxBackoff().toString());
    ps.setString(i++, spec.timeout().map(Duration::toString).orElse(null));
    ps.setString(i++, JsonWriter.write(new TreeMap<>(spec.labels())));
    i = bindInstant(ps, i, spec.startAt());
    ps.setArray(i++, connection.createArrayOf("uuid", job.dependsOn().stream().map(JobId::value).toArray(UUID[]::new)));
    ps.setObject(i++, toOffset(job.createdAt()));
    return bindMutable(ps, i, job);
  }

  /** The compare-and-set statement; bind with {@link #bindUpdate}. */
  public static String updateSql() {
    StringBuilder sql = new StringBuilder("UPDATE metopsis_job SET ");
    for (int i = 0; i < MUTABLE.length; i++) {
      sql.append(i == 0 ? "" : ", ").append(MUTABLE[i]).append(" = ?");
    }
    return sql.append(" WHERE id = ? AND version = ?").toString();
  }

  /** Binds {@link #updateSql()}: the replacement's mutable columns, then the id and expected version. */
  public void bindUpdate(PreparedStatement ps, Job expected, Job replacement) throws SQLException {
    int i = bindMutable(ps, 1, replacement);
    ps.setObject(i++, expected.id().value());
    ps.setLong(i, expected.version());
  }

  private static int bindMutable(PreparedStatement ps, int index, Job job) throws SQLException {
    int i = index;
    ps.setString(i++, job.status().name());
    ps.setInt(i++, job.attempt());
    ps.setLong(i++, job.version());
    ps.setBoolean(i++, job.cancelRequested());
    ps.setObject(i++, toOffset(job.updatedAt()));
    i = bindInstant(ps, i, job.queuedAt());
    i = bindInstant(ps, i, job.startedAt());
    i = bindInstant(ps, i, job.finishedAt());
    i = bindInstant(ps, i, job.notBefore());
    ps.setString(i++, job.worker().orElse(null));
    i = bindInstant(ps, i, job.leaseUntil());
    ps.setString(i++, job.error().orElse(null));
    Optional<JobProgress> progress = job.progress();
    if (progress.isPresent() && progress.get().percent().isPresent()) {
      ps.setDouble(i++, progress.get().percent().getAsDouble());
    } else {
      ps.setNull(i++, Types.DOUBLE);
    }
    ps.setString(i++, progress.flatMap(JobProgress::detail).orElse(null));
    return i;
  }

  // ---- reading ---------------------------------------------------------------------------------

  /**
   * Like {@link #read}, but a row that cannot be turned into a job (typically a payload type this
   * node does not know, written by a newer version during a rolling upgrade) is skipped with one
   * warning per job instead of failing the whole read. Database errors still propagate.
   */
  public Optional<Job> readOrSkip(ResultSet rs) throws SQLException {
    UUID id = rs.getObject("id", UUID.class);
    try {
      return Optional.of(read(rs));
    } catch (RuntimeException e) {
      if (reported.size() >= REPORTED_LIMIT) {
        reported.clear();
      }
      if (reported.add(id)) {
        LOG.warn("Skipping job {}: its row cannot be read by this version ({})", id, e.getMessage());
      }
      return Optional.empty();
    }
  }

  public Job read(ResultSet rs) throws SQLException {
    RetryPolicy retry =
        new RetryPolicy(
            rs.getInt("retry_max_attempts"),
            Duration.parse(rs.getString("retry_initial_backoff")),
            rs.getDouble("retry_multiplier"),
            Duration.parse(rs.getString("retry_max_backoff")));
    Map<String, String> labels =
        JsonReader.readObject(rs.getString("labels")).entrySet().stream()
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> String.valueOf(e.getValue())));
    JobSpec spec =
        new JobSpec(
            rs.getString("name"),
            codec.decode(new EncodedPayload(rs.getString("payload_type"), rs.getString("payload"))),
            rs.getInt("priority"),
            rs.getString("pool"),
            retry,
            Optional.ofNullable(rs.getString("timeout")).map(Duration::parse),
            labels,
            instant(rs, "start_at"));
    UUID[] deps = (UUID[]) rs.getArray("depends_on").getArray();
    Set<JobId> dependsOn = Arrays.stream(deps).map(JobId::new).collect(Collectors.toUnmodifiableSet());
    double percent = rs.getDouble("progress_percent");
    OptionalDouble percentValue = rs.wasNull() ? OptionalDouble.empty() : OptionalDouble.of(percent);
    Optional<String> detail = Optional.ofNullable(rs.getString("progress_detail"));
    Optional<JobProgress> progress =
        percentValue.isPresent() || detail.isPresent()
            ? Optional.of(new JobProgress(percentValue, detail))
            : Optional.empty();
    return new Job(
        new JobId(rs.getObject("id", UUID.class)),
        Optional.ofNullable(rs.getString("group_name")),
        spec,
        dependsOn,
        JobStatus.valueOf(rs.getString("status")),
        rs.getInt("attempt"),
        rs.getLong("version"),
        rs.getBoolean("cancel_requested"),
        instant(rs, "created_at").orElseThrow(),
        instant(rs, "updated_at").orElseThrow(),
        instant(rs, "queued_at"),
        instant(rs, "started_at"),
        instant(rs, "finished_at"),
        instant(rs, "not_before"),
        Optional.ofNullable(rs.getString("worker")),
        instant(rs, "lease_until"),
        Optional.ofNullable(rs.getString("error")),
        progress);
  }

  /** The database clock reading of the row's last write. */
  public static Instant changedAt(ResultSet rs) throws SQLException {
    return instant(rs, "changed_at").orElseThrow();
  }

  // ---- values ----------------------------------------------------------------------------------

  /** A timestamptz parameter value: microsecond precision, as the column stores it. */
  public static OffsetDateTime toOffset(Instant instant) {
    return OffsetDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
  }

  private static int bindInstant(PreparedStatement ps, int index, Optional<Instant> value) throws SQLException {
    if (value.isPresent()) {
      ps.setObject(index, toOffset(value.get()));
    } else {
      ps.setNull(index, Types.TIMESTAMP_WITH_TIMEZONE);
    }
    return index + 1;
  }

  private static Optional<Instant> instant(ResultSet rs, String column) throws SQLException {
    return Optional.ofNullable(rs.getObject(column, OffsetDateTime.class)).map(OffsetDateTime::toInstant);
  }
}
