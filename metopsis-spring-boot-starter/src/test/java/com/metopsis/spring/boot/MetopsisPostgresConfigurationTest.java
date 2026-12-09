package com.metopsis.spring.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.MetopsisException;
import com.metopsis.core.command.LogLevel;
import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobEngine;
import com.metopsis.jobs.JobHistory;
import com.metopsis.jobs.JobLogFilter;
import com.metopsis.jobs.JobLogLine;
import com.metopsis.jobs.JobSpec;
import com.metopsis.jobs.JobStatus;
import com.metopsis.jobs.postgres.PostgresJobLogStore;
import com.metopsis.jobs.postgres.PostgresJobStore;
import com.metopsis.jobs.spec.codec.JsonPayloadCodec;
import com.metopsis.jobs.store.JobStore;
import com.metopsis.jobs.task.TaskContext;
import com.metopsis.jobs.task.TaskHandler;
import com.metopsis.jobs.task.TaskPayload;
import com.metopsis.jobs.task.TaskRegistry;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers(disabledWithoutDocker = true)
class MetopsisPostgresConfigurationTest {

  /** Logs under chosen loggers, then succeeds. */
  record LogsLines() implements TaskPayload {
    @Override
    public String type() {
      return "test-logs-lines";
    }
  }

  /** Runs until released: a job still running when the context closes. */
  record Blocks() implements TaskPayload {
    @Override
    public String type() {
      return "test-blocks";
    }
  }

  private static final CountDownLatch STARTED = new CountDownLatch(1);
  private static final CountDownLatch NEVER = new CountDownLatch(1);

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(MetopsisProperties.class)
  static class PropertiesOnly {}

  /** The application's own payloads and handlers, as a real application would define them. */
  @Configuration(proxyBeanMethods = false)
  static class TestTasks {
    @org.springframework.context.annotation.Bean
    JsonPayloadCodec codec() {
      return JsonPayloadCodec.withBuiltIns()
          .register("test-logs-lines", LogsLines.class, p -> Map.<String, Object>of(), m -> new LogsLines())
          .register("test-blocks", Blocks.class, p -> Map.<String, Object>of(), m -> new Blocks());
    }

    @org.springframework.context.annotation.Bean
    TaskRegistry tasks(com.metopsis.core.FFmpeg ffmpeg) {
      return TaskRegistry.withBuiltIns(ffmpeg)
          .register(
              new TaskHandler<LogsLines>() {
                @Override
                public Class<LogsLines> payloadType() {
                  return LogsLines.class;
                }

                @Override
                public void execute(LogsLines payload, TaskContext context) {
                  context.log("com.metopsis.ffmpeg", LogLevel.INFO, "frame=1");
                  context.log("com.metopsis.ffmpeg", LogLevel.WARNING, "deprecated pixel format");
                  context.log("com.metopsis.jobs.task.test", LogLevel.INFO, "done");
                }
              })
          .register(
              new TaskHandler<Blocks>() {
                @Override
                public Class<Blocks> payloadType() {
                  return Blocks.class;
                }

                @Override
                public void execute(Blocks payload, TaskContext context) throws Exception {
                  STARTED.countDown();
                  NEVER.await();
                }
              });
    }
  }

  private static boolean ffmpegAvailable;

  @BeforeAll
  static void detectFfmpeg() {
    try {
      FFmpegBinary.locate();
      ffmpegAvailable = true;
    } catch (MetopsisException e) {
      ffmpegAvailable = false;
    }
  }

  private static ApplicationContextRunner fromYaml(ApplicationContextRunner runner, String resource) {
    return runner.withInitializer(ctx -> {
      try {
        new YamlPropertySourceLoader()
            .load(resource, new ClassPathResource(resource))
            .forEach(ps -> ctx.getEnvironment().getPropertySources().addFirst(ps));
      } catch (IOException e) {
        throw new IllegalStateException(e);
      }
    });
  }

  private static Throwable root(Throwable failure) {
    Throwable cause = failure;
    while (cause.getCause() != null) {
      cause = cause.getCause();
    }
    return cause;
  }

  // ---- binding and failure messages: no Docker, no database ------------------------------------

  @Test
  void bindsRetentionLogsAndDottedLoggerNamesFromYaml() {
    fromYaml(new ApplicationContextRunner().withUserConfiguration(PropertiesOnly.class), "metopsis-postgres-test.yaml")
        .run(ctx -> {
          assertNull(ctx.getStartupFailure());
          MetopsisProperties props = ctx.getBean(MetopsisProperties.class);
          assertEquals(MetopsisProperties.StoreType.POSTGRES, props.store().type());
          assertFalse(props.store().postgres().migrate());
          assertEquals(Duration.ofDays(7), props.store().retention().finishedJobs());
          assertEquals(Duration.ofMinutes(1), props.store().retention().checkEvery());
          assertTrue(props.logs().persist());
          assertEquals(Map.of("root", "debug", "com.metopsis.ffmpeg", "warn", "com.metopsis.jobs", "info"), props.logs().levels());

          JobLogFilter filter = MetopsisAutoConfiguration.logFilter(props.logs().levels());
          assertTrue(filter.accepts("some.other", LogLevel.DEBUG));
          assertFalse(filter.accepts("com.metopsis.ffmpeg", LogLevel.INFO));
          assertTrue(filter.accepts("com.metopsis.ffmpeg", LogLevel.WARNING));
          assertFalse(filter.accepts("com.metopsis.jobs.engine", LogLevel.DEBUG));
        });
  }

  @Test
  void defaultsKeepThirtyDaysAndMigrateAndDoNotPersistLogs() {
    new ApplicationContextRunner().withUserConfiguration(PropertiesOnly.class).run(ctx -> {
      MetopsisProperties props = ctx.getBean(MetopsisProperties.class);
      assertEquals(MetopsisProperties.StoreType.IN_MEMORY, props.store().type());
      assertTrue(props.store().postgres().migrate());
      assertEquals(Duration.ofDays(30), props.store().retention().finishedJobs());
      assertEquals(Duration.ofMinutes(10), props.store().retention().checkEvery());
      assertFalse(props.logs().persist());
      JobLogFilter defaults = MetopsisAutoConfiguration.logFilter(props.logs().levels());
      assertTrue(defaults.accepts("com.metopsis.ffmpeg", LogLevel.WARNING));
      assertFalse(defaults.accepts("com.metopsis.ffmpeg", LogLevel.INFO));
      assertTrue(defaults.accepts("anything", LogLevel.INFO));
    });
  }

  @Test
  void zeroRetentionKeepsFinishedJobsForever() {
    new ApplicationContextRunner()
        .withUserConfiguration(PropertiesOnly.class)
        .withPropertyValues("metopsis.store.retention.finished-jobs=0")
        .run(ctx -> {
          MetopsisProperties props = ctx.getBean(MetopsisProperties.class);
          assertTrue(props.store().retention().finishedJobs().isZero());
          assertEquals(Optional.empty(), MetopsisAutoConfiguration.history(props, null).keepFinished());
        });
    new ApplicationContextRunner().withUserConfiguration(PropertiesOnly.class).run(ctx -> {
      JobHistory history = MetopsisAutoConfiguration.history(ctx.getBean(MetopsisProperties.class), null);
      assertEquals(Optional.of(Duration.ofDays(30)), history.keepFinished());
    });
  }

  private final ApplicationContextRunner full =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(MetopsisPostgresConfiguration.class, MetopsisAutoConfiguration.class))
          .withPropertyValues("metopsis.engine.shutdown-grace=100ms");

  @Test
  void postgresWithoutADataSourceFailsNamingTheProperties() {
    assumeTrue(ffmpegAvailable, "needs FFmpeg");
    full.withPropertyValues("metopsis.store.type=postgres").run(ctx -> {
      assertNotNull(ctx.getStartupFailure());
      String message = root(ctx.getStartupFailure()).getMessage();
      assertTrue(message.contains("exactly one DataSource bean"), message);
      assertTrue(message.contains("spring.datasource.url"), message);
    });
  }

  @Test
  void persistingLogsWithTheInMemoryStoreFails() {
    assumeTrue(ffmpegAvailable, "needs FFmpeg");
    full.withPropertyValues("metopsis.logs.persist=true").run(ctx -> {
      assertNotNull(ctx.getStartupFailure());
      String message = root(ctx.getStartupFailure()).getMessage();
      assertTrue(message.contains("metopsis.logs.persist=true needs a persistent store"), message);
    });
  }

  @Test
  void healthGoesDownWhenTheChangeFeedIsDisconnectedLongerThanTheLease() {
    assumeTrue(ffmpegAvailable, "needs FFmpeg");
    full.run(ctx -> {
      FFmpegBinary binary = ctx.getBean(FFmpegBinary.class);
      JobEngine engine = ctx.getBean(JobEngine.class);
      Instant now = Instant.parse("2026-12-01T10:00:00Z");
      Clock clock = Clock.fixed(now, ZoneOffset.UTC);
      long leaseSeconds = engine.config().leaseDuration().toSeconds();

      Health connected = new MetopsisHealthIndicator(binary, engine, Optional::empty, clock).health();
      assertEquals(Status.UP, connected.getStatus(), connected.toString());
      assertEquals("connected", connected.getDetails().get("changeFeed"));

      Health brief =
          new MetopsisHealthIndicator(binary, engine, () -> Optional.of(now.minusSeconds(leaseSeconds - 1)), clock).health();
      assertEquals(Status.UP, brief.getStatus(), brief.toString());
      assertTrue(brief.getDetails().get("changeFeed").toString().startsWith("disconnected since"), brief.toString());

      Health lost =
          new MetopsisHealthIndicator(binary, engine, () -> Optional.of(now.minusSeconds(leaseSeconds + 1)), clock).health();
      assertEquals(Status.DOWN, lost.getStatus(), lost.toString());
    });
  }

  // ---- against a real database -----------------------------------------------------------------

  private static PostgreSQLContainer startDatabase() {
    PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");
    postgres.start();
    return postgres;
  }

  private ApplicationContextRunner onDatabase(PostgreSQLContainer postgres) {
    return new ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(DataSourceAutoConfiguration.class, MetopsisPostgresConfiguration.class, MetopsisAutoConfiguration.class))
        .withUserConfiguration(TestTasks.class)
        .withPropertyValues(
            "spring.datasource.url=" + postgres.getJdbcUrl(),
            "spring.datasource.username=" + postgres.getUsername(),
            "spring.datasource.password=" + postgres.getPassword(),
            "metopsis.store.type=postgres",
            "metopsis.engine.shutdown-grace=100ms",
            "metopsis.engine.poll-interval=100ms");
  }

  @Test
  void migratesRunsAJobEndToEndAndPersistsLogsPerTheFilter() throws Exception {
    assumeTrue(ffmpegAvailable, "needs FFmpeg");
    try (PostgreSQLContainer postgres = startDatabase()) {
      onDatabase(postgres)
          .withPropertyValues(
              "metopsis.logs.persist=true",
              "metopsis.logs.levels.root=info",
              "metopsis.logs.levels.com.metopsis.ffmpeg=warn")
          .run(ctx -> {
            assertNull(ctx.getStartupFailure());
            assertTrue(ctx.getBean(JobStore.class) instanceof PostgresJobStore);
            assertEquals(2, tableCount(postgres, "metopsis_schema_history", "success"), "V1 and V2 applied by Flyway");

            JobEngine engine = ctx.getBean(JobEngine.class);
            Job job = engine.submit(JobSpec.of("logs", new LogsLines()));
            assertEquals(JobStatus.SUCCEEDED, engine.whenTerminal(job.id()).get(30, TimeUnit.SECONDS).status());

            PostgresJobLogStore logs = ctx.getBean(PostgresJobLogStore.class);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            List<String> persisted = List.of();
            while (System.nanoTime() < deadline && !persisted.contains("done")) {
              persisted = logs.read(job.id(), 0, 100).stream().map(JobLogLine::message).toList();
              Thread.sleep(20);
            }
            assertTrue(persisted.contains("deprecated pixel format"), persisted.toString());
            assertTrue(persisted.contains("done"), persisted.toString());
            assertFalse(persisted.contains("frame=1"), persisted.toString());

            Health health = ctx.getBean(MetopsisHealthIndicator.class).health();
            assertEquals(Status.UP, health.getStatus(), health.toString());
            assertEquals("connected", health.getDetails().get("changeFeed"));
          });
    }
  }

  @Test
  void closingTheContextHandsRunningJobsBackBeforeTheStoreCloses() throws Exception {
    assumeTrue(ffmpegAvailable, "needs FFmpeg");
    try (PostgreSQLContainer postgres = startDatabase()) {
      java.util.concurrent.atomic.AtomicReference<Job> submitted = new java.util.concurrent.atomic.AtomicReference<>();
      onDatabase(postgres).run(ctx -> {
        JobEngine engine = ctx.getBean(JobEngine.class);
        submitted.set(engine.submit(JobSpec.of("blocks", new Blocks())));
        assertTrue(STARTED.await(20, TimeUnit.SECONDS));
      });
      // the context is closed: the engine handed the job back through a still-open store
      try (Connection c = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
          Statement st = c.createStatement();
          ResultSet rs = st.executeQuery("SELECT status, attempt FROM metopsis_job WHERE id = '" + submitted.get().id() + "'")) {
        assertTrue(rs.next());
        assertEquals("QUEUED", rs.getString(1));
        assertEquals(0, rs.getInt(2));
      }
      NEVER.countDown();
    }
  }

  private static int tableCount(PostgreSQLContainer postgres, String table, String successColumn) throws SQLException {
    try (Connection c = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Statement st = c.createStatement();
        ResultSet rs = st.executeQuery("SELECT count(*) FROM " + table + " WHERE " + successColumn)) {
      rs.next();
      return rs.getInt(1);
    }
  }
}
