package com.metopsis.server.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.MetopsisException;
import com.metopsis.engine.EngineConfig;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.store.InMemoryJobStore;
import com.metopsis.engine.store.JobStore;
import com.metopsis.engine.task.WriteFileTask;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;

class MetopsisAutoConfigurationTest {

  private static boolean ffmpegAvailable;

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(MetopsisAutoConfiguration.class))
          .withPropertyValues("metopsis.engine.shutdown-grace=100ms");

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

  @Test
  void bindsApplicationYamlAndMergesPoolsOverTheDefaults() {
    assumeTrue(ffmpegAvailable, "needs FFmpeg");
    fromYaml(runner, "metopsis-test.yaml").run(ctx -> {
      assertNull(ctx.getStartupFailure());
      EngineConfig config = ctx.getBean(JobEngine.class).config();
      assertEquals("test-worker", config.workerId());
      assertEquals(3, config.pools().get("cpu"));
      assertEquals(2, config.pools().get("nvenc"));
      assertEquals(EngineConfig.defaults().pools().get("default"), config.pools().get("default"));
      assertEquals(Duration.ofSeconds(10), config.leaseDuration());
      assertEquals(Duration.ofMillis(100), config.progressInterval());
      assertEquals(Duration.ofSeconds(1), config.pollInterval()); // default kept
      assertInstanceOf(InMemoryJobStore.class, ctx.getBean(JobStore.class));
    });
  }

  @Test
  void rejectsInvalidPoolSizesAtStartup() {
    runner.withPropertyValues("metopsis.engine.pools.cpu=0").run(ctx -> {
      Throwable failure = ctx.getStartupFailure();
      assertNotNull(failure);
      Throwable cause = failure;
      while (cause != null && !(cause instanceof BindValidationException)) {
        cause = cause.getCause();
      }
      assertNotNull(cause, () -> "expected a validation failure, got " + failure);
      assertTrue(cause.getMessage().contains("pools"), cause.getMessage());
    });
  }

  @Test
  void aMissingFfmpegHomeFailsFastWithItsPath(@TempDir Path empty) {
    runner.withPropertyValues("metopsis.ffmpeg.home=" + empty).run(ctx -> {
      Throwable failure = ctx.getStartupFailure();
      assertNotNull(failure);
      Throwable cause = failure;
      while (cause.getCause() != null && !(cause instanceof MetopsisException)) {
        cause = cause.getCause();
      }
      assertInstanceOf(MetopsisException.class, cause);
      assertTrue(cause.getMessage().contains(empty.toAbsolutePath().toString()), cause.getMessage());
    });
  }

  @Test
  void applicationBeansWin() {
    assumeTrue(ffmpegAvailable, "needs FFmpeg");
    InMemoryJobStore own = new InMemoryJobStore();
    runner.withBean("myStore", JobStore.class, () -> own).run(ctx -> assertSame(own, ctx.getBean(JobStore.class)));
  }

  @Test
  void healthReportsFfmpegAndPools() {
    assumeTrue(ffmpegAvailable, "needs FFmpeg");
    runner.run(ctx -> {
      Health health = ctx.getBean(MetopsisHealthIndicator.class).health();
      assertEquals(Status.UP, health.getStatus(), health.toString());
      assertTrue(health.getDetails().get("version").toString().startsWith("8"), health.toString());
      assertInstanceOf(Map.class, health.getDetails().get("pools"));
      ctx.getBean(JobEngine.class).close();
      assertEquals(Status.DOWN, ctx.getBean(MetopsisHealthIndicator.class).health().getStatus());
    });
  }

  @Test
  void metricsCountJobEventsAndGaugePools(@TempDir Path dir) {
    assumeTrue(ffmpegAvailable, "needs FFmpeg");
    runner.withBean(MeterRegistry.class, SimpleMeterRegistry::new).run(ctx -> {
      MeterRegistry registry = ctx.getBean(MeterRegistry.class);
      ctx.getBean(MetopsisMetrics.class).bindTo(registry);
      JobEngine engine = ctx.getBean(JobEngine.class);

      Path file = dir.resolve("hello.txt");
      var job = engine.submit(JobSpec.of("write", new WriteFileTask(file, "hello")));
      engine.whenTerminal(job.id()).get(10, TimeUnit.SECONDS);
      assertEquals("hello", Files.readString(file));

      // events reach listeners asynchronously; the terminal future may complete first
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (registry.find("metopsis.job.events").tag("type", "job-succeeded").counter() == null
          && System.nanoTime() < deadline) {
        Thread.sleep(10);
      }
      assertEquals(1.0, registry.get("metopsis.job.events").tag("type", "job-succeeded").counter().count());
      assertEquals(
          (double) engine.config().pools().get("default"),
          registry.get("metopsis.pool.capacity").tag("pool", "default").gauge().value());
      assertEquals(0.0, registry.get("metopsis.pool.in.use").tag("pool", "default").gauge().value());
    });
  }
}
