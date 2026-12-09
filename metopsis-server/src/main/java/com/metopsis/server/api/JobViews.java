package com.metopsis.server.api;

import com.metopsis.api.JobEventView;
import com.metopsis.api.JobNodeView;
import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.api.LogLineView;
import com.metopsis.api.PlanStepView;
import com.metopsis.api.PlanView;
import com.metopsis.api.PoolView;
import com.metopsis.api.ProgressView;
import com.metopsis.api.SubmissionView;
import com.metopsis.api.TaskView;
import com.metopsis.api.ValidationView;
import com.metopsis.api.VideoRenditionView;
import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobEvent;
import com.metopsis.jobs.JobGraph;
import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobLogLine;
import com.metopsis.jobs.JobProgress;
import com.metopsis.jobs.JobStatus;
import com.metopsis.jobs.PoolUsage;
import com.metopsis.jobs.spec.JobFileCompiler;
import com.metopsis.jobs.spec.codec.EncodedPayload;
import com.metopsis.jobs.spec.codec.JsonPayloadCodec;
import com.metopsis.jobs.task.TaskPayload;
import com.metopsis.media.packaging.AudioRendition;
import com.metopsis.media.packaging.HlsContent;
import com.metopsis.media.packaging.HlsPlan;
import com.metopsis.media.packaging.HlsRequest;
import com.metopsis.media.packaging.MasterMode;
import com.metopsis.media.packaging.PackagingStep;
import com.metopsis.media.packaging.SubtitleRendition;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Maps engine objects to the REST contract ({@code com.metopsis.api}). */
@Component
public final class JobViews {

  private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

  private final JsonPayloadCodec codec;
  private final JsonMapper json;

  public JobViews(JsonPayloadCodec codec, JsonMapper json) {
    this.codec = codec;
    this.json = json;
  }

  public JobView job(Job job) {
    return new JobView(
        job.id().toString(),
        job.group().orElse(null),
        job.spec().name(),
        state(job.status()),
        job.spec().priority(),
        job.spec().pool(),
        job.spec().labels(),
        job.attempt(),
        job.spec().retry().maxAttempts(),
        job.dependsOn().stream().map(JobId::toString).sorted().toList(),
        job.cancelRequested(),
        job.createdAt(),
        job.updatedAt(),
        job.queuedAt().orElse(null),
        job.startedAt().orElse(null),
        job.finishedAt().orElse(null),
        job.notBefore().orElse(null),
        job.spec().startAt().orElse(null),
        job.worker().orElse(null),
        job.error().orElse(null),
        job.progress().map(JobViews::progress).orElse(null),
        task(job.spec().payload()),
        job.version());
  }

  public JobEventView event(long sequence, JobEvent event) {
    return new JobEventView(sequence, event.type(), event.at(), job(event.job()));
  }

  public static LogLineView logLine(JobLogLine line) {
    return new LogLineView(line.sequence(), line.at(), line.attempt(), line.level().ffmpegName(), line.logger(), line.message());
  }

  public static PoolView pool(PoolUsage pool) {
    return new PoolView(pool.name(), pool.capacity(), pool.inUse());
  }

  public SubmissionView submission(JobFileCompiler.Compilation compilation, List<Job> jobs) {
    return new SubmissionView(
        compilation.graph().group().orElse(null),
        jobs.stream().map(this::job).toList(),
        compilation.plans().values().stream().flatMap(p -> p.warnings().stream()).toList());
  }

  public static ValidationView validation(JobFileCompiler.Compilation compilation) {
    JobGraph graph = compilation.graph();
    return new ValidationView(
        graph.group().orElse(null),
        compilation.plans().entrySet().stream().map(JobViews::plan).toList(),
        graph.nodes().stream()
            .map(n -> new JobNodeView(n.key(), n.spec().name(), n.spec().pool(), n.dependsOn().stream().sorted().toList()))
            .toList(),
        compilation.pools().stream().sorted().toList());
  }

  private static PlanView plan(Entry<String, HlsPlan> entry) {
    HlsPlan plan = entry.getValue();
    HlsRequest request = plan.request();
    boolean merge = request.master() == MasterMode.MERGE;
    boolean video = request.includes(HlsContent.VIDEO);
    return new PlanView(
        entry.getKey(),
        !merge ? "hls" : request.includes(HlsContent.AUDIO) ? "hls-audio" : "hls-subtitles",
        request.source().toString(),
        request.outputDirectory().toString(),
        merge ? "merge" : "write",
        video ? request.hardware().name() : null,
        video ? request.codec().name().toLowerCase(Locale.ROOT) : null,
        request.strategy().name().toLowerCase(Locale.ROOT).replace('_', '-'),
        plan.video().stream()
            .map(v -> new VideoRenditionView(v.name(), v.width(), v.height(), v.bitrateKbps(), v.maxRateKbps(), v.level().codecs()))
            .toList(),
        plan.audio().stream().map(AudioRendition::name).toList(),
        plan.subtitles().stream().map(SubtitleRendition::name).toList(),
        plan.steps().stream().map(JobViews::step).toList(),
        plan.warnings());
  }

  private static PlanStepView step(PackagingStep step) {
    String kind =
        switch (step) {
          case PackagingStep.Encode e -> e.kind().name().toLowerCase(Locale.ROOT);
          case PackagingStep.WriteFile w -> w.path().getFileName().toString().equals(HlsPlan.MASTER_PLAYLIST) ? "master" : "playlist";
          case PackagingStep.UpdateMaster u -> "master";
        };
    return new PlanStepView(step.id(), kind, step.description(), step.dependsOn());
  }

  private static ProgressView progress(JobProgress p) {
    return new ProgressView(p.percent().isPresent() ? p.percent().getAsDouble() : null, p.detail().orElse(null));
  }

  /** Payloads the codec does not know (application task types without a codec) show only their type. */
  private TaskView task(TaskPayload payload) {
    EncodedPayload encoded;
    try {
      encoded = codec.encode(payload);
    } catch (IllegalArgumentException unknown) {
      return new TaskView(payload.type(), Map.of());
    }
    return new TaskView(encoded.type(), json.readValue(encoded.json(), MAP));
  }

  static JobState state(JobStatus status) {
    return switch (status) {
      case WAITING -> JobState.WAITING;
      case QUEUED -> JobState.QUEUED;
      case RUNNING -> JobState.RUNNING;
      case SUCCEEDED -> JobState.SUCCEEDED;
      case FAILED -> JobState.FAILED;
      case CANCELLED -> JobState.CANCELLED;
      case SKIPPED -> JobState.SKIPPED;
    };
  }

  static JobStatus status(JobState state) {
    return switch (state) {
      case WAITING -> JobStatus.WAITING;
      case QUEUED -> JobStatus.QUEUED;
      case RUNNING -> JobStatus.RUNNING;
      case SUCCEEDED -> JobStatus.SUCCEEDED;
      case FAILED -> JobStatus.FAILED;
      case CANCELLED -> JobStatus.CANCELLED;
      case SKIPPED -> JobStatus.SKIPPED;
    };
  }
}
