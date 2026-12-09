package com.metopsis.jobs.postgres;

import com.metopsis.core.command.LogLevel;
import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobLogLine;
import com.metopsis.jobs.postgres.internal.JobRows;
import com.metopsis.jobs.store.JobLogStore;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * {@link JobLogStore} in the table {@code metopsis_job_log} (migration V2). Appends are batched and
 * idempotent ({@code ON CONFLICT DO NOTHING} on job and sequence); lines of a job that no longer
 * exists are dropped, as the job's retention would have removed them anyway.
 *
 * <p>What this holds is what the engine's {@code JobLogFilter} let through. The node that ran a job
 * also serves its own unfiltered tail; every other node serves these persisted lines.
 */
public final class PostgresJobLogStore implements JobLogStore {

  /** Upper bound of one {@link #read} page. */
  public static final int MAX_READ = 5000;

  private final DataSource dataSource;

  public PostgresJobLogStore(DataSource dataSource) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
  }

  @Override
  public void append(JobId job, List<JobLogLine> lines) {
    if (lines.isEmpty()) {
      return;
    }
    String sql =
        "INSERT INTO metopsis_job_log (job_id, sequence, at, attempt, level, logger, message)"
            + " SELECT ?, ?, ?, ?, ?, ?, ? WHERE EXISTS (SELECT 1 FROM metopsis_job WHERE id = ?)"
            + " ON CONFLICT DO NOTHING";
    try (Connection c = dataSource.getConnection()) {
      c.setAutoCommit(false);
      try (PreparedStatement ps = c.prepareStatement(sql)) {
        for (JobLogLine line : lines) {
          ps.setObject(1, job.value());
          ps.setLong(2, line.sequence());
          ps.setObject(3, JobRows.toOffset(line.at()));
          ps.setInt(4, line.attempt());
          ps.setString(5, line.level().name());
          ps.setString(6, clean(line.logger()));
          ps.setString(7, clean(line.message()));
          ps.setObject(8, job.value());
          ps.addBatch();
        }
        ps.executeBatch();
        c.commit();
      } catch (SQLException | RuntimeException e) {
        try {
          c.rollback();
        } catch (SQLException rollbackFailure) {
          e.addSuppressed(rollbackFailure);
        }
        throw e;
      }
    } catch (SQLException e) {
      throw new PostgresStoreException("Appending " + lines.size() + " log lines of " + job + " failed", e);
    }
  }

  @Override
  public List<JobLogLine> read(JobId job, long after, int limit) {
    if (limit < 1) {
      return List.of();
    }
    String sql =
        "SELECT sequence, at, attempt, level, logger, message FROM metopsis_job_log"
            + " WHERE job_id = ? AND sequence > ? ORDER BY sequence LIMIT ?";
    try (Connection c = dataSource.getConnection()) {
      c.setAutoCommit(true);
      return read(c, sql, job, after, limit);
    } catch (SQLException e) {
      throw new PostgresStoreException("Reading the log of " + job + " failed", e);
    }
  }

  private static List<JobLogLine> read(Connection c, String sql, JobId job, long after, int limit) throws SQLException {
    try (PreparedStatement ps = c.prepareStatement(sql)) {
      ps.setObject(1, job.value());
      ps.setLong(2, after);
      ps.setInt(3, Math.min(limit, MAX_READ));
      try (ResultSet rs = ps.executeQuery()) {
        List<JobLogLine> lines = new ArrayList<>();
        while (rs.next()) {
          lines.add(
              new JobLogLine(
                  rs.getLong("sequence"),
                  rs.getObject("at", OffsetDateTime.class).toInstant(),
                  rs.getInt("attempt"),
                  LogLevel.valueOf(rs.getString("level")),
                  rs.getString("logger"),
                  rs.getString("message")));
        }
        return lines;
      }
    }
  }

  /** PostgreSQL text cannot hold NUL. */
  private static String clean(String text) {
    return text.indexOf('\0') < 0 ? text : text.replace("\0", "");
  }
}
