package com.metopsis.engine.jobfile;

import com.metopsis.core.Capabilities;
import com.metopsis.core.FFprobe;
import com.metopsis.core.MetopsisException;
import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.filter.FilterChain;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.MasterUpdate;
import com.metopsis.core.hls.PlaylistParser;
import com.metopsis.core.hls.Rendition;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.media.HlsJobs;
import com.metopsis.engine.jobfile.JobFile.JobDefinition;
import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import com.metopsis.engine.task.FFmpegTask;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.extract.StreamExtraction;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.HlsPlanner;
import com.metopsis.core.media.packaging.HlsRequest;
import com.metopsis.core.media.packaging.MasterMode;
import com.metopsis.core.media.packaging.PackagingStep;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Turns a {@link JobFile} into a {@link JobGraph}.
 *
 * <p>An {@code hls}, {@code hls-audio} or {@code hls-subtitles} job becomes one job per plan step,
 * keyed {@code <id>/<step>} (e.g. {@code movie/video-720p}): its dependencies attach to the steps
 * that start the plan, and jobs that depend on it wait for its {@code master} step (which writes the
 * master, or merges the added tracks into it). Planning probes the input, so an {@code hls}
 * input must exist when the file is compiled; produce intermediate files in a separate batch.
 */
public final class JobFileCompiler {

  /** Label carrying the job's key in the file, e.g. {@code movie/master}. */
  public static final String KEY_LABEL = "job";

  /**
   * Label carrying the job file's task type ({@code extract}, {@code hls-audio}): what the job is
   * for, which its payload does not say (an extract runs as an FFmpeg task).
   */
  public static final String TYPE_LABEL = "type";

  private final FFprobe ffprobe;
  private final Optional<Capabilities> capabilities;
  private final JobRefResolver resolver;

  private JobFileCompiler(FFprobe ffprobe, Optional<Capabilities> capabilities, JobRefResolver resolver) {
    this.ffprobe = Objects.requireNonNull(ffprobe);
    this.capabilities = capabilities;
    this.resolver = Objects.requireNonNull(resolver);
  }

  public static JobFileCompiler using(FFprobe ffprobe) {
    return new JobFileCompiler(ffprobe, Optional.empty(), JobRefResolver.none());
  }

  /** Also checks every plan against the FFmpeg build. */
  public JobFileCompiler checking(Capabilities value) {
    return new JobFileCompiler(ffprobe, Optional.of(value), resolver);
  }

  /** Finds the jobs of earlier batches the file's {@code after:} entries name (an engine's jobs). */
  public JobFileCompiler resolving(JobRefResolver value) {
    return new JobFileCompiler(ffprobe, capabilities, value);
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
    // several extracts of one source probe it once
    Map<Path, ProbeResult> probes = new HashMap<>();

    for (JobDefinition job : file.jobs()) {
      String path = "jobs[" + job.id() + "].task";
      try {
        switch (job.task()) {
          case TaskDefinition.Hls hls -> {
            HlsPlan plan = plan(hls.input(), request(hls));
            capabilities.ifPresent(c -> plan.requirements().requireSatisfiedBy(c));
            plans.put(job.id(), plan);
            expandHls(job, plan, pending, exits);
          }
          case TaskDefinition.HlsTracks tracks -> {
            HlsPlan plan = plan(tracks.input(), request(tracks));
            capabilities.ifPresent(c -> plan.requirements().requireSatisfiedBy(c));
            plans.put(job.id(), plan);
            expandHls(job, plan, pending, exits);
          }
          case TaskDefinition.Ffmpeg ff -> {
            FFmpegTask task =
                new FFmpegTask(ff.arguments(), ff.createDirectories(), ff.mediaDuration(), Optional.of(ff.workingDirectory()));
            single(job, job.pool().orElse(JobSpec.DEFAULT_POOL), task, pending, exits);
          }
          case TaskDefinition.Extract ex -> {
            FFmpegTask task = extract(ex, probes);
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
    // jobs of earlier batches the file waits for, found now: a typo is a problem, not a job that never starts
    Map<String, Set<JobId>> externals = new HashMap<>();
    for (JobDefinition job : file.jobs()) {
      for (int i = 0; i < job.after().size(); i++) {
        JobFile.After after = job.after().get(i);
        try {
          externals.computeIfAbsent(job.id(), k -> new HashSet<>()).add(resolver.resolve(after));
        } catch (IllegalArgumentException e) {
          problems.add(new Problem("jobs[" + job.id() + "].after[" + i + "]", after.describe() + ": " + e.getMessage()));
        }
      }
    }
    checkTrackFolders(file, plans, problems);
    if (!problems.isEmpty()) {
      throw new JobFileException(problems);
    }

    JobGraph.Builder builder = file.group().map(JobGraph::builder).orElseGet(JobGraph::builder);
    for (PendingNode node : pending) {
      List<String> deps = new ArrayList<>(node.internalDependencies());
      if (node.entry()) {
        node.owner().dependsOn().forEach(d -> deps.add(exits.get(d)));
      }
      // jobs of earlier batches: waited for by the job's first steps, so by all of it
      Set<JobId> external = node.entry() ? externals.getOrDefault(node.owner().id(), Set.of()) : Set.of();
      JobSpec spec = node.owner().startAt().map(node.spec()::withStartAt).orElse(node.spec());
      builder.add(new JobGraph.Node(node.key(), spec, Set.copyOf(deps), external));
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

  /**
   * A track added to a package must not take a folder the package already has: the encode would
   * overwrite that track's segments before the master is merged. The package is what is on disk
   * (when it exists at compile time) plus what the other jobs of the file write into the same
   * folder. {@code replace: true} allows replacing a track on disk or one a {@code hls} job makes;
   * two jobs of one file adding the same folder would race, and are always refused. So is a track
   * job that does not wait for the job of the file writing its package: it would find no master
   * to update, or have its tracks dropped when that job writes the master after it.
   */
  private static void checkTrackFolders(JobFile file, Map<String, HlsPlan> plans, List<Problem> problems) {
    Map<String, List<String>> dependencies = new HashMap<>();
    file.jobs().forEach(j -> dependencies.put(j.id(), j.dependsOn()));
    for (JobDefinition job : file.jobs()) {
      if (!(job.task() instanceof TaskDefinition.HlsTracks tracks) || !plans.containsKey(job.id())) {
        continue;
      }
      HlsPlan plan = plans.get(job.id());
      Path packageDir = plan.request().outputDirectory();
      String at = "jobs[" + job.id() + "].task";
      Map<String, String> taken = new LinkedHashMap<>();
      Path master = packageDir.resolve(HlsPlan.MASTER_PLAYLIST);
      if (Files.exists(master)) {
        try {
          MasterPlaylist onDisk = PlaylistParser.parseMaster(Files.readString(master));
          if (!plan.audio().isEmpty()) {
            MasterUpdate.requireMergeable(onDisk, Rendition.Type.AUDIO);
          }
          if (!plan.subtitles().isEmpty()) {
            MasterUpdate.requireMergeable(onDisk, Rendition.Type.SUBTITLES);
          }
          onDisk.renditions().forEach(r -> taken.put(folderKey(folderOf(r.uri())), "the package on disk"));
        } catch (IOException | IllegalArgumentException e) {
          problems.add(new Problem(at + ".output", master + " cannot be extended: " + e.getMessage()));
          continue;
        }
      }
      Map<String, String> racing = new LinkedHashMap<>();
      plans.forEach((otherId, other) -> {
        if (!otherId.equals(job.id()) && other.request().outputDirectory().equals(packageDir)) {
          Map<String, String> into = other.request().master() == MasterMode.MERGE ? racing : taken;
          folders(other).forEach(f -> into.put(folderKey(f), "job '" + otherId + "'"));
          if (other.request().master() == MasterMode.WRITE && !waitsFor(job.id(), otherId, dependencies)) {
            problems.add(
                new Problem(
                    "jobs[" + job.id() + "].dependsOn",
                    "job '" + otherId + "' writes the package this job adds to: add it to dependsOn, so the tracks are added"
                        + " once the package is written"));
          }
        }
      });
      for (String folder : folders(plan)) {
        String key = folderKey(folder);
        if (racing.containsKey(key)) {
          problems.add(new Problem(at, folder + " is also added by " + racing.get(key) + "; give one of them another name (name: ...)"));
        } else if (taken.containsKey(key) && !tracks.replace()) {
          problems.add(
              new Problem(
                  at,
                  folder + " is already in the package (" + taken.get(key) + "): add this track beside it with name: "
                      + folder.substring(folder.indexOf('/') + 1) + "-2, or set replace: true to re-encode it"));
        }
      }
    }
  }

  /** Whether job {@code id} runs after {@code other}: directly or through the jobs it depends on. */
  private static boolean waitsFor(String id, String other, Map<String, List<String>> dependencies) {
    Deque<String> todo = new ArrayDeque<>(dependencies.getOrDefault(id, List.of()));
    Set<String> seen = new HashSet<>();
    while (!todo.isEmpty()) {
      String next = todo.pop();
      if (next.equals(other)) {
        return true;
      }
      if (seen.add(next)) {
        todo.addAll(dependencies.getOrDefault(next, List.of()));
      }
    }
    return false;
  }

  /** {@code audio/it}, {@code sub/it-forced}: the folders a plan writes tracks into. */
  private static List<String> folders(HlsPlan plan) {
    List<String> out = new ArrayList<>();
    plan.audio().forEach(a -> out.add("audio/" + a.name()));
    plan.subtitles().forEach(s -> out.add("sub/" + s.name()));
    return out;
  }

  /** Folders compared ignoring case: {@code audio/IT} and {@code audio/it} are one on Windows and macOS. */
  private static String folderKey(String folder) {
    return folder.toLowerCase(Locale.ROOT);
  }

  private static String folderOf(String uri) {
    int slash = uri.lastIndexOf('/');
    return slash < 0 ? uri : uri.substring(0, slash);
  }

  private record PendingNode(JobDefinition owner, String key, JobSpec spec, List<String> internalDependencies, boolean entry) {}

  private HlsPlan plan(Path input, HlsRequest request) throws InterruptedException {
    if (!Files.exists(input)) {
      throw new MetopsisException("input " + input + " does not exist (hls inputs are probed when the file is compiled)");
    }
    return HlsPlanner.plan(ffprobe.probe(input), request);
  }

  private static HlsRequest request(TaskDefinition.Hls hls) {
    return HlsRequest.of(hls.input(), hls.output())
        .withLadder(hls.ladder())
        .withCodec(hls.codec())
        .withHardware(hls.hardware())
        .withStrategy(hls.strategy())
        .withSegmentDuration(hls.segmentDuration())
        .withSegmentFormat(hls.segmentFormat())
        .withAudio(hls.audio())
        .withContents(hls.contents())
        // last: picks are checked against what the package contains
        .withPicks(hls.picks());
  }

  /** The package in {@code output} need not exist yet: its master is merged into when the job runs. */
  private static HlsRequest request(TaskDefinition.HlsTracks tracks) {
    return HlsRequest.addTracks(tracks.input(), tracks.output(), tracks.content())
        .withSegmentDuration(tracks.segmentDuration())
        .withSegmentFormat(tracks.segmentFormat())
        .withAudio(tracks.audio())
        .withTrackOptions(tracks.tracks());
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
      JobSpec spec = node.spec().withLabel(KEY_LABEL, key).withLabel(TYPE_LABEL, job.task().type());
      pending.add(new PendingNode(job, key, renamed(spec, job, node.key()), deps, entry));
    }
    exits.put(job.id(), job.id() + "/master");
  }

  private static JobSpec renamed(JobSpec spec, JobDefinition job, String stepKey) {
    return new JobSpec(job.name() + " · " + stepKey, spec.payload(), spec.priority(), spec.pool(), spec.retry(), spec.timeout(), spec.labels(), spec.startAt());
  }

  private static void single(
      JobDefinition job, String pool, FFmpegTask task, List<PendingNode> pending, Map<String, String> exits) {
    JobSpec spec =
        JobSpec.of(job.name(), task)
            .withPriority(job.priority())
            .withPool(pool)
            .withRetry(job.retry());
    if (job.timeout().isPresent()) {
      spec = spec.withTimeout(job.timeout().get());
    }
    for (Map.Entry<String, String> label : job.labels().entrySet()) {
      spec = spec.withLabel(label.getKey(), label.getValue());
    }
    // after the file's labels: job and type are what the UI and the API rely on
    spec = spec.withLabel(KEY_LABEL, job.id()).withLabel(TYPE_LABEL, job.task().type());
    pending.add(new PendingNode(job, job.id(), spec, List.of(), true));
    exits.put(job.id(), job.id());
  }

  private FFmpegTask extract(TaskDefinition.Extract ex, Map<Path, ProbeResult> probes) throws InterruptedException {
    if (!Files.exists(ex.input())) {
      throw new MetopsisException("input " + ex.input() + " does not exist (extract inputs are probed when the file is compiled)");
    }
    ProbeResult source = probes.get(ex.input());
    if (source == null) {
      source = ffprobe.probe(ex.input());
      probes.put(ex.input(), source);
    }
    StreamExtraction.Plan plan =
        StreamExtraction.plan(source, new StreamExtraction.Request(ex.input(), ex.stream(), ex.output(), ex.codec(), ex.bitrateKbps()));
    capabilities.ifPresent(c -> plan.requirements().requireSatisfiedBy(c));
    Path folder = ex.output().toAbsolutePath().getParent();
    return new FFmpegTask(plan.command().toArguments(), folder == null ? List.of() : List.of(folder), source.duration());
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
