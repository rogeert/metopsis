package com.metopsis.jobs.postgres;

import com.metopsis.jobs.contract.ContractPayloads;
import com.metopsis.jobs.spec.codec.JsonPayloadCodec;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One PostgreSQL container per test JVM (started on first use, removed by Testcontainers' reaper),
 * and a fresh, migrated database per call, so tests never see each other's jobs. Test classes carry
 * {@code @Testcontainers(disabledWithoutDocker = true)}; this class only runs when Docker is there.
 *
 * <p>The schema is applied with Flyway exactly as an application would: the module's migrations
 * folder and its own history table.
 */
public final class PostgresFixture {

  private static final AtomicInteger DATABASES = new AtomicInteger();
  private static PostgreSQLContainer container;

  private PostgresFixture() {
    // static helpers
  }

  private static synchronized PostgreSQLContainer container() {
    if (container == null) {
      PostgreSQLContainer started = new PostgreSQLContainer("postgres:18-alpine");
      started.start();
      container = started;
    }
    return container;
  }

  /** A new empty database with the store's schema applied; the returned source opens plain connections to it. */
  public static DataSource freshDatabase() {
    PostgreSQLContainer postgres = container();
    String name = "metopsis_test_" + DATABASES.incrementAndGet();
    try (Connection admin = postgres.createConnection("");
        Statement st = admin.createStatement()) {
      st.execute("CREATE DATABASE " + name);
    } catch (SQLException e) {
      throw new IllegalStateException("Cannot create database " + name, e);
    }
    String url = "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/" + name;
    DataSource dataSource = new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword());
    Flyway.configure()
        .dataSource(dataSource)
        .locations(PostgresSchema.MIGRATIONS)
        .table(PostgresSchema.HISTORY_TABLE)
        .load()
        .migrate();
    return dataSource;
  }

  /** The built-in payloads plus the contract tests' {@link ContractPayloads.Noop}. */
  public static JsonPayloadCodec codec() {
    return JsonPayloadCodec.withBuiltIns()
        .register(
            "contract-noop",
            ContractPayloads.Noop.class,
            noop -> Map.<String, Object>of("name", noop.name()),
            m -> new ContractPayloads.Noop((String) m.get("name")));
  }

  /** Ends the change-feed backend of {@code workerId}'s store, as a network failure or failover would. */
  public static void terminateFeed(DataSource dataSource, String workerId) throws SQLException {
    try (Connection c = dataSource.getConnection();
        PreparedStatement ps =
            c.prepareStatement(
                "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE application_name = ?")) {
      ps.setString(1, "metopsis-feed-" + workerId);
      ps.execute();
    }
  }

  /** How many backends listen as {@code workerId}'s change feed. */
  public static int feedBackends(DataSource dataSource, String workerId) throws SQLException {
    try (Connection c = dataSource.getConnection();
        PreparedStatement ps =
            c.prepareStatement("SELECT count(*) FROM pg_stat_activity WHERE application_name = ?")) {
      ps.setString(1, "metopsis-feed-" + workerId);
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        return rs.getInt(1);
      }
    }
  }

  /** Plain connections, no pooling: enough for tests and free of the java.naming module. */
  private record DriverManagerDataSource(String url, String user, String password) implements DataSource {
    @Override
    public Connection getConnection() throws SQLException {
      return DriverManager.getConnection(url, user, password);
    }

    @Override
    public Connection getConnection(String username, String pwd) throws SQLException {
      return DriverManager.getConnection(url, username, pwd);
    }

    @Override
    public java.io.PrintWriter getLogWriter() {
      return null;
    }

    @Override
    public void setLogWriter(java.io.PrintWriter out) {}

    @Override
    public void setLoginTimeout(int seconds) {}

    @Override
    public int getLoginTimeout() {
      return 0;
    }

    @Override
    public java.util.logging.Logger getParentLogger() {
      return java.util.logging.Logger.getGlobal();
    }

    @Override
    public <T> T unwrap(Class<T> type) throws SQLException {
      throw new SQLException("not a wrapper");
    }

    @Override
    public boolean isWrapperFor(Class<?> type) {
      return false;
    }
  }
}
