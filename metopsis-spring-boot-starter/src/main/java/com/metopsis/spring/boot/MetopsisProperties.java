package com.metopsis.spring.boot;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * {@code metopsis.*} configuration, e.g. in {@code application.yaml}:
 *
 * <pre>{@code
 * metopsis:
 *   ffmpeg:
 *     home: /opt/ffmpeg          # optional; else -Dmetopsis.ffmpeg.home, METOPSIS_FFMPEG_HOME, PATH
 *   engine:
 *     pools: { cpu: 2, nvenc: 3 }
 *     lease-duration: 30s
 *   store:
 *     type: in-memory            # or postgres: uses the application's DataSource
 *     postgres: { migrate: true }
 *     retention: { finished-jobs: 30d, check-every: 10m }   # 0 keeps finished jobs forever
 *   logs:
 *     persist: false             # postgres store only
 *     levels: { root: info, com.metopsis.ffmpeg: warn }
 * }</pre>
 */
@ConfigurationProperties("metopsis")
@Validated
public record MetopsisProperties(
    @Valid @DefaultValue FFmpegProperties ffmpeg,
    @Valid @DefaultValue EngineProperties engine,
    @Valid @DefaultValue StoreProperties store,
    @Valid @DefaultValue LogsProperties logs) {

  /**
   * Where FFmpeg lives.
   *
   * @param home directory with {@code ffmpeg} and {@code ffprobe} (or its parent with {@code
   *     bin/}); when unset, the system property, the environment variable and the PATH are searched
   */
  public record FFmpegProperties(Path home) {}

  /**
   * The job engine of this node.
   *
   * @param workerId unique per node; defaults to host name and process id
   * @param pools permits per pool, merged over the defaults ({@code default}: half the cores,
   *     {@code cpu}: 1); a hardware profile's pool (e.g. {@code nvenc}) must be listed here
   * @param pollInterval how often idle workers look for work another node submitted
   * @param leaseDuration how long a claim lasts without a heartbeat; renewed every third of it
   * @param agingStep a waiting job gains one priority point per step
   * @param progressInterval minimum time between published progress updates per job
   * @param shutdownGrace how long running jobs may finish at shutdown before being handed back
   */
  public record EngineProperties(
      String workerId,
      Map<@NotBlank String, @NotNull @Min(1) Integer> pools,
      @DefaultValue("1s") @NotNull Duration pollInterval,
      @DefaultValue("30s") @NotNull Duration leaseDuration,
      @DefaultValue("1m") @NotNull Duration agingStep,
      @DefaultValue("250ms") @NotNull Duration progressInterval,
      @DefaultValue("30s") @NotNull Duration shutdownGrace) {

    public EngineProperties {
      pools = pools == null ? Map.of() : Map.copyOf(pools);
    }
  }

  /**
   * Where jobs are kept.
   *
   * @param type {@code in-memory} (default) or {@code postgres}
   * @param postgres PostgreSQL specifics
   * @param retention how long finished jobs are kept, for either store
   */
  public record StoreProperties(
      @DefaultValue("in-memory") @NotNull StoreType type,
      @Valid @DefaultValue PostgresProperties postgres,
      @Valid @DefaultValue RetentionProperties retention) {}

  /**
   * @param migrate apply the store's schema at startup (Flyway, history table {@code
   *     metopsis_schema_history}); set to false when a DBA runs the migrations
   */
  public record PostgresProperties(@DefaultValue("true") boolean migrate) {}

  /**
   * Finished jobs older than {@code finishedJobs} are deleted, with their persisted logs, unless an
   * unfinished job still depends on them.
   *
   * @param finishedJobs {@code 0} keeps them forever
   * @param checkEvery how often the purge runs
   */
  public record RetentionProperties(
      @DefaultValue("30d") @NotNull Duration finishedJobs, @DefaultValue("10m") @NotNull Duration checkEvery) {}

  /**
   * Persisting job log lines beyond the worker that ran the job (postgres store only).
   *
   * @param persist keep log lines in the database, filtered by {@code levels}
   * @param levels logback-style thresholds: {@code root} and dotted logger prefixes, longest prefix
   *     wins ({@code trace|debug|verbose|info|warn|error|fatal|off}); empty means {@code root: info,
   *     com.metopsis.ffmpeg: warn}
   */
  public record LogsProperties(@DefaultValue("false") boolean persist, Map<String, String> levels) {

    public LogsProperties {
      levels = levels == null ? Map.of() : Map.copyOf(levels);
    }
  }

  public enum StoreType {
    /** Jobs live in this JVM and are lost on restart. Single node only. */
    IN_MEMORY,
    /** Jobs live in PostgreSQL: they survive restarts and any number of nodes share them. */
    POSTGRES
  }
}
