package com.metopsis.spring.boot;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.jobs.EngineConfig;
import com.metopsis.jobs.JobEngine;
import com.metopsis.jobs.JobHistory;
import com.metopsis.jobs.JobLogFilter;
import com.metopsis.jobs.spec.codec.JsonPayloadCodec;
import com.metopsis.jobs.store.InMemoryJobStore;
import com.metopsis.jobs.store.JobLogStore;
import com.metopsis.jobs.store.JobStore;
import com.metopsis.jobs.task.TaskRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires FFmpeg, the job store and the job engine. Every bean backs off when the application
 * defines its own (e.g. a {@link TaskRegistry} with extra task types, or a persistent {@link
 * JobStore}).
 *
 * <p>FFmpeg is located at startup and a missing installation fails the context: a node that cannot
 * run FFmpeg would accept jobs only to fail them. An installation older than {@link
 * FFmpegBinary#MINIMUM_SUPPORTED} starts, but reports DOWN in health.
 */
@AutoConfiguration(after = MetopsisPostgresConfiguration.class)
@EnableConfigurationProperties(MetopsisProperties.class)
public class MetopsisAutoConfiguration {

  private static final Logger LOG = LoggerFactory.getLogger(MetopsisAutoConfiguration.class);

  public MetopsisAutoConfiguration() {}

  @Bean
  @ConditionalOnMissingBean
  public FFmpegBinary metopsisFFmpegBinary(MetopsisProperties properties) {
    FFmpegBinary binary =
        properties.ffmpeg().home() != null
            ? FFmpegBinary.inDirectory(properties.ffmpeg().home())
            : FFmpegBinary.locate();
    LOG.info("Using FFmpeg at {}", binary.ffmpeg());
    return binary;
  }

  @Bean
  @ConditionalOnMissingBean
  public FFmpeg metopsisFFmpeg(FFmpegBinary binary) {
    return FFmpeg.of(binary);
  }

  @Bean
  @ConditionalOnMissingBean
  public FFprobe metopsisFFprobe(FFmpegBinary binary) {
    return FFprobe.of(binary);
  }

  @Bean
  @ConditionalOnMissingBean
  public TaskRegistry metopsisTaskRegistry(FFmpeg ffmpeg) {
    return TaskRegistry.withBuiltIns(ffmpeg);
  }

  /** Renders task payloads as JSON (REST views); a persistent store will use it to store them. */
  @Bean
  @ConditionalOnMissingBean
  public JsonPayloadCodec metopsisPayloadCodec() {
    return JsonPayloadCodec.withBuiltIns();
  }

  /**
   * The in-memory store. The PostgreSQL store is defined by {@link MetopsisPostgresConfiguration},
   * which is ordered first; reaching the {@code POSTGRES} case means that configuration backed off.
   */
  @Bean
  @ConditionalOnMissingBean
  public JobStore metopsisJobStore(MetopsisProperties properties) {
    return switch (properties.store().type()) {
      case IN_MEMORY -> new InMemoryJobStore();
      case POSTGRES ->
          throw new IllegalStateException(
              "metopsis.store.type=postgres needs metopsis-jobs-postgres (with Flyway and the PostgreSQL"
                  + " driver) on the classpath and exactly one DataSource bean: configure spring.datasource.url"
                  + " (and spring.datasource.username/password), or define the DataSource yourself");
    };
  }

  /** Started here; closed with the context, which lets running jobs finish for the grace period. */
  @Bean(destroyMethod = "close")
  @ConditionalOnMissingBean
  public JobEngine metopsisJobEngine(
      MetopsisProperties properties, JobStore store, TaskRegistry tasks, ObjectProvider<JobLogStore> logStore) {
    // takes the store as a parameter: Spring destroys the engine (which hands running jobs back to
    // the store) before the store and its data source
    return JobEngine.start(engineConfig(properties.engine()), store, tasks, history(properties, logStore.getIfAvailable()));
  }

  static JobHistory history(MetopsisProperties properties, JobLogStore logStore) {
    JobHistory history = JobHistory.none();
    MetopsisProperties.RetentionProperties retention = properties.store().retention();
    if (!retention.finishedJobs().isZero()) {
      history = history.withRetention(retention.finishedJobs(), retention.checkEvery());
    }
    if (properties.logs().persist()) {
      if (logStore == null) {
        throw new IllegalStateException(
            "metopsis.logs.persist=true needs a persistent store: set metopsis.store.type=postgres (the"
                + " in-memory store keeps only each node's log tail)");
      }
      history = history.withLogs(logStore, logFilter(properties.logs().levels()));
    }
    return history;
  }

  static JobLogFilter logFilter(Map<String, String> levels) {
    if (levels.isEmpty()) {
      return JobLogFilter.parse("info", Map.of("com.metopsis.ffmpeg", "warn"));
    }
    Map<String, String> loggers = new HashMap<>(levels);
    String root = loggers.remove("root");
    return JobLogFilter.parse(root != null ? root : "info", loggers);
  }

  static EngineConfig engineConfig(MetopsisProperties.EngineProperties engine) {
    EngineConfig defaults = EngineConfig.defaults();
    Map<String, Integer> pools = new HashMap<>(defaults.pools());
    pools.putAll(engine.pools());
    EngineConfig config =
        new EngineConfig(
            engine.workerId() != null ? engine.workerId() : defaults.workerId(),
            pools,
            engine.pollInterval(),
            engine.leaseDuration(),
            engine.agingStep(),
            engine.progressInterval(),
            engine.shutdownGrace(),
            defaults.clock());
    return config;
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(HealthIndicator.class)
  static class HealthConfiguration {

    @Bean
    @ConditionalOnMissingBean(name = "metopsisHealthIndicator")
    MetopsisHealthIndicator metopsisHealthIndicator(
        FFmpegBinary binary, JobEngine engine, ObjectProvider<ChangeFeedStatus> changeFeed) {
      return new MetopsisHealthIndicator(binary, engine, changeFeed.getIfAvailable());
    }
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(MeterBinder.class)
  static class MetricsConfiguration {

    @Bean
    @ConditionalOnMissingBean
    MetopsisMetrics metopsisMetrics(JobEngine engine) {
      return new MetopsisMetrics(engine);
    }
  }
}
