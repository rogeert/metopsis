package com.metopsis.engine.hls;

import com.metopsis.core.Capabilities;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.RetryPolicy;
import com.metopsis.engine.task.FFmpegTask;
import com.metopsis.engine.task.TaskPayload;
import com.metopsis.engine.task.UpdateMasterTask;
import com.metopsis.engine.task.WriteFileTask;
import com.metopsis.engine.task.EncryptSegmentsTask;
import com.metopsis.engine.task.WriteKeyTask;
import com.metopsis.engine.task.WriteMasterTask;
import com.metopsis.core.hls.PlaylistWriter;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.PackagingStep;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Turns an {@link HlsPlan} into a {@link JobGraph}: one job per step, the plan's step dependencies
 * becoming job dependencies. With {@code PER_RENDITION} plans the renditions then encode in
 * parallel, bounded by the pools.
 *
 * <p>Pools: video steps go to the pool named after the hardware profile ({@code cpu}, {@code
 * nvenc}, ...), everything else to {@code default}: an audio-only or subtitles-only plan needs no
 * video pool. Configure those pools on the engine.
 */
public final class HlsJobs {

  private HlsJobs() {}

  /**
   * Scheduling options.
   *
   * @param videoPool pool for video encodes; defaults to the hardware profile's name
   * @param timeout per-attempt limit for encode steps
   */
  public record Options(
      int priority, RetryPolicy retry, Optional<String> videoPool, Optional<Duration> timeout, Map<String, String> labels) {

    public Options {
      Objects.requireNonNull(retry);
      Objects.requireNonNull(videoPool);
      Objects.requireNonNull(timeout);
      labels = Map.copyOf(labels);
    }

    /** Default priority, two attempts per step with 30 s backoff, no timeout. */
    public static Options defaults() {
      return new Options(JobSpec.DEFAULT_PRIORITY, RetryPolicy.attempts(2), Optional.empty(), Optional.empty(), Map.of());
    }

    public Options withPriority(int value) {
      return new Options(value, retry, videoPool, timeout, labels);
    }

    public Options withRetry(RetryPolicy value) {
      return new Options(priority, value, videoPool, timeout, labels);
    }

    public Options withVideoPool(String value) {
      return new Options(priority, retry, Optional.of(value), timeout, labels);
    }

    public Options withTimeout(Duration value) {
      return new Options(priority, retry, videoPool, Optional.of(value), labels);
    }

    public Options withLabel(String key, String value) {
      Map<String, String> copy = new HashMap<>(labels);
      copy.put(key, value);
      return new Options(priority, retry, videoPool, timeout, copy);
    }
  }

  public static JobGraph graph(HlsPlan plan, String group) {
    return graph(plan, group, Options.defaults());
  }

  /** Like {@link #graph(HlsPlan, String, Options)}, failing fast if FFmpeg lacks what the plan needs. */
  public static JobGraph graph(HlsPlan plan, String group, Options options, Capabilities capabilities) {
    plan.requirements().requireSatisfiedBy(capabilities);
    return graph(plan, group, options);
  }

  public static JobGraph graph(HlsPlan plan, String group, Options options) {
    String videoPool = options.videoPool().orElse(plan.request().hardware().name());
    String title = plan.request().source().getFileName().toString();
    JobGraph.Builder builder = JobGraph.builder(group);
    for (PackagingStep step : plan.steps()) {
      TaskPayload payload =
          switch (step) {
            case PackagingStep.Encode e -> {
              FFmpegTask task = new FFmpegTask(e.command().toArguments(), e.directories(), e.mediaDuration());
              yield task;
            }
            // the master under its lock: a track job may merge into this package at the same time
            case PackagingStep.WriteMaster m -> new WriteMasterTask(m.path(), PlaylistWriter.write(m.playlist()));
            case PackagingStep.WriteFile w -> new WriteFileTask(w.path(), w.content());
            case PackagingStep.UpdateMaster u -> new UpdateMasterTask(u.path(), u.updates());
            case PackagingStep.WriteKey k -> new WriteKeyTask(k.encryption().kid(), k.encryption().keyStore(), k.existing());
            case PackagingStep.EncryptSegments s ->
                new EncryptSegmentsTask(s.encryption().kid(), s.encryption().keyStore(), s.directories());
          };
      String pool =
          step instanceof PackagingStep.Encode e && e.kind() == PackagingStep.Kind.VIDEO ? videoPool : JobSpec.DEFAULT_POOL;
      JobSpec spec =
          JobSpec.of(title + " · " + step.description(), payload)
              .withPriority(options.priority())
              .withPool(pool)
              .withRetry(step instanceof PackagingStep.Encode ? options.retry() : RetryPolicy.attempts(3).withBackoff(Duration.ofSeconds(1), Duration.ofSeconds(5)))
              .withLabel("step", step.id())
              .withLabel("source", plan.request().source().toString());
      if (step instanceof PackagingStep.Encode && options.timeout().isPresent()) {
        spec = spec.withTimeout(options.timeout().get());
      }
      for (Map.Entry<String, String> label : options.labels().entrySet()) {
        spec = spec.withLabel(label.getKey(), label.getValue());
      }
      builder.add(step.id(), spec, step.dependsOn().toArray(String[]::new));
    }
    return builder.build();
  }
}
