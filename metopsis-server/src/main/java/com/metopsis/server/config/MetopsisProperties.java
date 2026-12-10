package com.metopsis.server.config;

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
 *     max-finished-jobs: 1000
 * }</pre>
 */
@ConfigurationProperties("metopsis")
@Validated
public record MetopsisProperties(@Valid @DefaultValue FFmpegProperties ffmpeg, @Valid @DefaultValue EngineProperties engine) {

  /**
   * Where FFmpeg lives.
   *
   * @param home directory with {@code ffmpeg} and {@code ffprobe} (or its parent with {@code
   *     bin/}); when unset, the system property, the environment variable and the PATH are searched
   */
  public record FFmpegProperties(Path home) {}

  /**
   * The job engine.
   *
   * @param pools permits per pool, merged over the defaults ({@code default}: half the cores,
   *     {@code cpu}: 1); a hardware profile's pool (e.g. {@code nvenc}) must be listed here
   * @param maxFinishedJobs finished jobs kept in memory; the oldest are forgotten beyond it
   * @param logLinesPerJob the length of each job's log tail
   * @param agingStep a waiting job gains one priority point per step
   * @param progressInterval minimum time between published progress updates per job
   * @param shutdownGrace how long running jobs may finish at shutdown; then they are stopped and
   *     marked failed
   */
  public record EngineProperties(
      Map<@NotBlank String, @NotNull @Min(1) Integer> pools,
      @DefaultValue("1000") @Min(0) int maxFinishedJobs,
      @DefaultValue("500") @Min(1) int logLinesPerJob,
      @DefaultValue("1m") @NotNull Duration agingStep,
      @DefaultValue("250ms") @NotNull Duration progressInterval,
      @DefaultValue("30s") @NotNull Duration shutdownGrace) {

    public EngineProperties {
      pools = pools == null ? Map.of() : Map.copyOf(pools);
    }
  }
}
