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
 *     type: in-memory
 * }</pre>
 */
@ConfigurationProperties("metopsis")
@Validated
public record MetopsisProperties(
    @Valid @DefaultValue FFmpegProperties ffmpeg,
    @Valid @DefaultValue EngineProperties engine,
    @Valid @DefaultValue StoreProperties store) {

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

  /** Where jobs are kept. Only {@code in-memory} exists for now; JDBC comes next. */
  public record StoreProperties(@DefaultValue("in-memory") @NotNull StoreType type) {}

  public enum StoreType {
    /** Jobs live in this JVM and are lost on restart. Single node only. */
    IN_MEMORY
  }
}
