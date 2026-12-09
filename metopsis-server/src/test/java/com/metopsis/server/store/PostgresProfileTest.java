package com.metopsis.server.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.metopsis.api.JobView;
import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobEngine;
import com.metopsis.jobs.JobSpec;
import com.metopsis.jobs.JobStatus;
import com.metopsis.jobs.postgres.PostgresJobStore;
import com.metopsis.jobs.store.JobStore;
import com.metopsis.jobs.task.WriteFileTask;
import com.metopsis.server.TestSupport;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The shipped "postgres" profile: the placeholders resolve, the DataSource the default profile
 * excludes is back, the schema is applied and jobs are served through Jackson 3 even though Flyway
 * brings Jackson 2 onto the classpath.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"metopsis.engine.poll-interval=50ms", "metopsis.engine.shutdown-grace=200ms"})
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
@EnabledIf("com.metopsis.server.TestSupport#ffmpegAvailable")
class PostgresProfileTest {

  private static final Path DIR = TestSupport.tempDirectory();
  private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    POSTGRES.start();
    registry.add("METOPSIS_DB_URL", POSTGRES::getJdbcUrl);
    registry.add("METOPSIS_DB_USER", POSTGRES::getUsername);
    registry.add("METOPSIS_DB_PASSWORD", POSTGRES::getPassword);
    registry.add("metopsis.server.jobs-directory", DIR::toString);
  }

  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;
  @Autowired JobEngine engine;
  @Autowired JobStore store;
  @Autowired DataSource dataSource;

  @Test
  void jobsLiveInPostgresAndAreServedAsJson() throws Exception {
    assertInstanceOf(PostgresJobStore.class, store);
    Job job = engine.submit(JobSpec.of("pg", new WriteFileTask(DIR.resolve("pg.txt"), "hello")));
    assertEquals(JobStatus.SUCCEEDED, engine.whenTerminal(job.id()).get(30, TimeUnit.SECONDS).status());

    MockHttpServletResponse response = mvc.perform(get("/api/jobs")).andReturn().getResponse();
    assertEquals(200, response.getStatus(), response.getContentAsString());
    List<JobView> jobs = json.readValue(response.getContentAsString(), new TypeReference<>() {});
    assertTrue(jobs.stream().anyMatch(j -> j.id().equals(job.id().toString())), jobs.toString());

    try (var c = dataSource.getConnection();
        var rs = c.createStatement().executeQuery("SELECT count(*) FROM metopsis_schema_history WHERE success")) {
      rs.next();
      assertTrue(rs.getInt(1) >= 1);
    }
  }
}
