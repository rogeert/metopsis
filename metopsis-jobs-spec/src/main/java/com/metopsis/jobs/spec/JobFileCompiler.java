package com.metopsis.jobs.spec;

import com.metopsis.core.Capabilities;
import com.metopsis.core.FFprobe;
import com.metopsis.core.MetopsisException;
import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.filter.FilterChain;
import com.metopsis.core.filter.Filters;
import com.metopsis.jobs.JobGraph;
import com.metopsis.jobs.JobSpec;
import com.metopsis.jobs.media.HlsJobs;
import com.metopsis.jobs.spec.JobFile.JobDefinition;
import com.metopsis.jobs.spec.JobFile.TaskDefinition;
import com.metopsis.jobs.task.FFmpegTask;
import com.metopsis.media.MediaPlanningException;
import com.metopsis.media.packaging.HlsPlan;
import com.metopsis.media.packaging.HlsPlanner;
import com.metopsis.media.packaging.HlsRequest;
import com.metopsis.media.packaging.PackagingStep;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Turns a {@link JobFile} into a {@link JobGraph}.
 *
 * <p>An {@code hls} job becomes one job per plan step, keyed {@code <id>/<step>} (e.g. {@code
 * movie/video-v_720p}): its dependencies attach to the steps that start the plan, and jobs that
 * depend on it wait for its {@code master} step. Planning probes the input, so an {@code hls}
 * input must exist when the file is compiled; produce intermediate files in a separate batch.
 */
public final class JobFileCompiler {

  /** Label carrying the job's key in the file, e.g. {@code movie/master}. */
  public static final String KEY_LABEL = "job";

  private final FFprobe ffprobe;
  private final Optional<Capabilities> capabilities;

  private JobFileCompiler(FFprobe ffprobe, Optional<Capabilities> capabilities) {
    this.ffprobe = Objects.requireNonNull(ffprobe);
    this.capabilities = capabilities;
  }

  public static JobFileCompiler using(FFprobe ffprobe) {
    return new JobFileCompiler(ffprobe, Optional.empty());
  }

  /** Also checks every plan against the FFmpeg build. */
  public JobFileCompiler checking(Capabilities value) {
    return new JobFileCompiler(ffprobe, Optional.of(value));
  }

  /**
   * The compiled graph and, for inspection or dry runs, the HLS plans by job id.
   *
   * @param pools every pool the graph uses, so a runner can make sure they exist
   */
  public record Compilation(JobGraph graph, Map<String, HlsPlan> plans, Set<String> pools) {
    public Compilation {
      Objects.requireNonNull(graph);
      plans = Map.copyOf(plans);
      pools = Set.copyOf(pools);
    }
  }

  /** @throws JobFileException if an input cannot be probed or a plan cannot be made */
  public Compilation compile(JobFile file) throws InterruptedException {
    List<Problem> problems = new ArrayList<>();
    Map<String, HlsPlan> plans = new LinkedHashMap<>();
    // entry steps receive the job's dependencies; the exit key is what dependents wait for
    Map<String, String> exits = new HashMap<>();
    List<PendingNode> pending = new ArrayList<>();

    for (JobDefinition job : file.jobs()) {
      String path = "jobs[" + job.id() + "].task";
      try {
        switch (job.task()) {
          case TaskDefinition.Hls hls -> {
            HlsPlan plan = plan(hls);
            capabilities.ifPresent(c -> plan.requirements().requireSatisfiedBy(c));
            plans.put(job.id(), plan);
            expandHls(job, plan, pending, exits);
          }
          case TaskDefinition.Ffmpeg ff -> {
            FFmpegTask task =
                new FFmpegTask(ff.arguments(), ff.createDirectories(), ff.mediaDuration(), Optional.of(ff.workingDirectory()));
            single(job, job.pool().orElse(JobSpec.DEFAULT_POOL), task, pending, exits);
          }
          case TaskDefinition.Thumbnails th -> {
            FFmpegTask task = thumbnails(th);
            single(job, job.pool().orElse(JobSpec.DEFAULT_POOL), task, pending, exits);
          }
        }
      } catch (MediaPlanningException e) {
        problems.add(new Problem(path, e.getMessage()));
      } catch (MetopsisException e) {
        problems.add(new Problem(path + ".input", e.getMessage()));
      }
    }
    if (!problems.isEmpty()) {
      throw new JobFileException(problems);
    }

    JobGraph.Builder builder = file.group().map(JobGraph::builder).orElseGet(JobGraph::builder);
    for (PendingNode node : pending) {
      List<String> deps = new ArrayList<>(node.internalDependencies());
      if (node.entry()) {
        node.owner().dependsOn().forEach(d -> deps.add(exits.get(d)));
      }
      builder.add(node.key(), node.spec(), deps.toArray(String[]::new));
    }
    JobGraph graph;
    try {
      graph = builder.build();
    } catch (IllegalArgumentException e) {
      throw JobFileException.of("jobs", e.getMessage());
    }
    Set<String> pools = graph.nodes().stream().map(n -> n.spec().pool()).collect(Collectors.toSet());
    return new Compilation(graph, plans, pools);
  }

  private record PendingNode(JobDefinition owner, String key, JobSpec spec, List<String> internalDependencies, boolean entry) {}

  private HlsPlan plan(TaskDefinition.Hls hls) throws InterruptedException {
    if (!Files.exists(hls.input())) {
      throw new MetopsisException("input " + hls.input() + " does not exist (hls inputs are probed when the file is compiled)");
    }
    HlsRequest request =
        HlsRequest.of(hls.input(), hls.output())
            .withLadder(hls.ladder())
            .withCodec(hls.codec())
            .withHardware(hls.hardware())
            .withStrategy(hls.strategy())
            .withSegmentDuration(hls.segmentDuration())
            .withSegmentFormat(hls.segmentFormat())
            .withAudio(hls.audio())
            .withSubtitles(hls.subtitles());
    return HlsPlanner.plan(ffprobe.probe(hls.input()), request);
  }

  private static void expandHls(
      JobDefinition job, HlsPlan plan, List<PendingNode> pending, Map<String, String> exits) {
    HlsJobs.Options options = HlsJobs.Options.defaults().withPriority(job.priority()).withRetry(job.retry());
    if (job.pool().isPresent()) {
      options = options.withVideoPool(job.pool().get());
    }
    if (job.timeout().isPresent()) {
      options = options.withTimeout(job.timeout().get());
    }
    for (Map.Entry<String, String> label : job.labels().entrySet()) {
      options = options.withLabel(label.getKey(), label.getValue());
    }
    JobGraph sub = HlsJobs.graph(plan, job.id(), options);
    for (JobGraph.Node node : sub.nodes()) {
      String key = job.id() + "/" + node.key();
      List<String> deps = node.dependsOn().stream().map(d -> job.id() + "/" + d).toList();
      boolean entry = node.dependsOn().isEmpty();
      JobSpec spec = node.spec().withLabel(KEY_LABEL, key);
      pending.add(new PendingNode(job, key, renamed(spec, job, node.key()), deps, entry));
    }
    exits.put(job.id(), job.id() + "/master");
  }

  private static JobSpec renamed(JobSpec spec, JobDefinition job, String stepKey) {
    return new JobSpec(job.name() + " · " + stepKey, spec.payload(), spec.priority(), spec.pool(), spec.retry(), spec.timeout(), spec.labels());
  }

  private static void single(
      JobDefinition job, String pool, FFmpegTask task, List<PendingNode> pending, Map<String, String> exits) {
    JobSpec spec =
        JobSpec.of(job.name(), task)
            .withPriority(job.priority())
            .withPool(pool)
            .withRetry(job.retry())
            .withLabel(KEY_LABEL, job.id());
    if (job.timeout().isPresent()) {
      spec = spec.withTimeout(job.timeout().get());
    }
    for (Map.Entry<String, String> label : job.labels().entrySet()) {
      spec = spec.withLabel(label.getKey(), label.getValue());
    }
    pending.add(new PendingNode(job, job.id(), spec, List.of(), true));
    exits.put(job.id(), job.id());
  }

  private FFmpegTask thumbnails(TaskDefinition.Thumbnails th) throws InterruptedException {
    Optional<Duration> duration = Files.exists(th.input()) ? ffprobe.probe(th.input()).duration() : Optional.empty();
    String rate = "1/" + BigDecimal.valueOf(th.every().toMillis()).movePointLeft(3).stripTrailingZeros().toPlainString();
    FFmpegCommand command =
        FFmpegCommand.create()
            .global(g -> g.withOverwrite(true))
            .input(Input.of(th.input()))
            .output(
                Output.to(th.output().resolve("thumb_%05d.jpg"))
                    .map(StreamSpecifier.video(0).fromInput(0))
                    .videoFilter(FilterChain.of(Filters.fps(rate)).then(Filters.scale(Integer.toString(th.width()), "-2")))
                    .option("-q:v", "3"));
    return new FFmpegTask(command.toArguments(), List.of(th.output()), duration);
  }

  /** Steps of a plan as a readable list, for dry runs. */
  public static List<String> describe(HlsPlan plan) {
    return plan.steps().stream()
        .map(s -> s.id() + (s.dependsOn().isEmpty() ? "" : " ← " + s.dependsOn())
            + (s instanceof PackagingStep.Encode e ? "  [" + e.kind().name().toLowerCase(java.util.Locale.ROOT) + "]" : ""))
        .toList();
  }
}
