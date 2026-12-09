package com.metopsis.server.config;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.json.JsonPayloadCodec;
import com.metopsis.engine.task.TaskRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * FFmpeg and the job engine, from {@link MetopsisProperties}.
 *
 * <p>FFmpeg is located at startup and a missing installation fails the context: a server that
 * cannot run FFmpeg would accept jobs only to fail them. An installation older than {@link
 * FFmpegBinary#MINIMUM_SUPPORTED} starts, but reports DOWN in health.
 */
@Configuration(proxyBeanMethods = false)
public class EngineConfiguration {

  private static final Logger LOG = LoggerFactory.getLogger(EngineConfiguration.class);

  public EngineConfiguration() {}

  @Bean
  public FFmpegBinary ffmpegBinary(MetopsisProperties properties) {
    FFmpegBinary binary =
        properties.ffmpeg().home() != null
            ? FFmpegBinary.inDirectory(properties.ffmpeg().home())
            : FFmpegBinary.locate();
    LOG.info("Using FFmpeg at {}", binary.ffmpeg());
    return binary;
  }

  @Bean
  public FFmpeg ffmpeg(FFmpegBinary binary) {
    return FFmpeg.of(binary);
  }

  @Bean
  public FFprobe ffprobe(FFmpegBinary binary) {
    return FFprobe.of(binary);
  }

  @Bean
  public TaskRegistry taskRegistry(FFmpeg ffmpeg) {
    return TaskRegistry.withBuiltIns(ffmpeg);
  }

  /** Renders task payloads as JSON in the REST views. */
  @Bean
  public JsonPayloadCodec payloadCodec() {
    return JsonPayloadCodec.withBuiltIns();
  }

  /**
   * Closed with the context: running jobs get the shutdown grace to finish, and whatever is still
   * unfinished is marked failed, with the events delivered to the listeners first.
   */
  @Bean(destroyMethod = "close")
  public JobEngine jobEngine(MetopsisProperties properties, TaskRegistry tasks) {
    MetopsisProperties.EngineProperties engine = properties.engine();
    JobEngine.Builder builder =
        JobEngine.builder()
            .tasks(tasks)
            .maxFinishedJobs(engine.maxFinishedJobs())
            .logLinesPerJob(engine.logLinesPerJob())
            .agingStep(engine.agingStep())
            .progressInterval(engine.progressInterval())
            .shutdownGrace(engine.shutdownGrace());
    engine.pools().forEach(builder::pool);
    return builder.build();
  }

  @Bean
  public MetopsisHealthIndicator metopsisHealthIndicator(FFmpegBinary binary, JobEngine engine) {
    return new MetopsisHealthIndicator(binary, engine);
  }

  @Bean
  public MetopsisMetrics metopsisMetrics(JobEngine engine) {
    return new MetopsisMetrics(engine);
  }
}
