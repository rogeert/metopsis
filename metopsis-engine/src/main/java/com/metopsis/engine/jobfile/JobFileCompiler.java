package com.metopsis.engine.jobfile;

import com.metopsis.core.Capabilities;
import com.metopsis.core.FFprobe;
import com.metopsis.core.MetopsisException;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.packaging.HlsEncryption;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.PackagingStep;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.JobId;
import com.metopsis.engine.jobfile.JobFile.JobDefinition;
import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * Turns a {@link JobFile} into a {@link JobGraph}: each task through its {@link TaskCompiler}, the
 * jobs into a graph by {@link GraphAssembly}, and the tracks added to packages checked by {@link
 * TrackFolderCheck}.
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

  private final TaskCompiler.Prober prober;
  private final Optional<Capabilities> capabilities;
  private final JobRefResolver resolver;
  private final Optional<Path> keyStore;

  private JobFileCompiler(TaskCompiler.Prober prober, Optional<Capabilities> capabilities, JobRefResolver resolver, Optional<Path> keyStore) {
    this.prober = Objects.requireNonNull(prober);
    this.capabilities = capabilities;
    this.resolver = Objects.requireNonNull(resolver);
    this.keyStore = Objects.requireNonNull(keyStore);
  }

  public static JobFileCompiler using(FFprobe ffprobe) {
    Objects.requireNonNull(ffprobe);
    return using(ffprobe::probe);
  }

  /** Probes with {@code prober} (tests). */
  static JobFileCompiler using(TaskCompiler.Prober prober) {
    return new JobFileCompiler(prober, Optional.empty(), JobRefResolver.none(), Optional.empty());
  }

  /** Also checks every plan against the FFmpeg build. */
  public JobFileCompiler checking(Capabilities value) {
    return new JobFileCompiler(prober, Optional.of(value), resolver, keyStore);
  }

  /** Finds the jobs of earlier batches the file's {@code after:} entries name (an engine's jobs). */
  public JobFileCompiler resolving(JobRefResolver value) {
    return new JobFileCompiler(prober, capabilities, value, keyStore);
  }

  /**
   * Where the content keys of encrypted packages go ({@code encryption: aes-128}). It must not be
   * inside a folder that is served: the key would be downloadable next to the segments it opens.
   */
  public JobFileCompiler keyStore(Path value) {
    return new JobFileCompiler(prober, capabilities, resolver, Optional.of(value.toAbsolutePath().normalize()));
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
    GraphAssembly assembly = new GraphAssembly();
    Map<Path, HlsEncryption> packageKeys = new HashMap<>();
    for (JobDefinition job : file.jobs()) {
      if (job.task() instanceof TaskDefinition.Hls h && h.encrypted()) {
        if (keyStore.isEmpty()) {
          problems.add(new Problem("jobs[" + job.id() + "].task.encryption",
              "needs a key store, outside the served folder: metopsis.server.playback.key-store on the server, --key-store with the CLI"));
        } else {
          packageKeys.put(h.output().toAbsolutePath().normalize(), HlsEncryption.aes128(keyStore.get()));
        }
      }
    }
    if (!problems.isEmpty()) {
      throw new JobFileException(problems);
    }
    TaskCompiler.Context context = new TaskCompiler.Context(prober, capabilities, keyStore, packageKeys);
    var hls = new TaskCompiler.HlsCompiler(context);
    var hlsTracks = new TaskCompiler.HlsTracksCompiler(context);
    var ffmpeg = new TaskCompiler.FfmpegCompiler();
    var extract = new TaskCompiler.ExtractCompiler(context);
    var thumbnails = new TaskCompiler.ThumbnailsCompiler(context);

    for (JobDefinition job : file.jobs()) {
      String path = "jobs[" + job.id() + "].task";
      try {
        TaskCompiler.Compiled compiled =
            switch (job.task()) {
              case TaskDefinition.Hls t -> hls.compile(t);
              case TaskDefinition.HlsTracks t -> hlsTracks.compile(t);
              case TaskDefinition.Ffmpeg t -> ffmpeg.compile(t);
              case TaskDefinition.Extract t -> extract.compile(t);
              case TaskDefinition.Thumbnails t -> thumbnails.compile(t);
            };
        if (compiled instanceof TaskCompiler.Compiled.Planned p) {
          plans.put(job.id(), p.plan());
        }
        assembly.add(job, compiled);
      } catch (MediaPlanningException e) {
        problems.add(new Problem(path, e.getMessage()));
      } catch (MetopsisException e) {
        problems.add(new Problem(path + ".input", e.getMessage()));
      }
    }
    Map<String, Set<JobId>> externals = externals(file, problems);
    TrackFolderCheck.check(file, plans, problems);
    if (!problems.isEmpty()) {
      throw new JobFileException(problems);
    }
    JobGraph graph;
    try {
      graph = assembly.build(file.group(), externals);
    } catch (IllegalArgumentException e) {
      throw JobFileException.of("jobs", e.getMessage());
    }
    Set<String> pools = graph.nodes().stream().map(n -> n.spec().pool()).collect(Collectors.toSet());
    return new Compilation(graph, plans, pools);
  }

  /** Jobs of earlier batches the file waits for, found now: a typo is a problem, not a job that never starts. */
  private Map<String, Set<JobId>> externals(JobFile file, List<Problem> problems) {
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
    return externals;
  }

  /** Steps of a plan as a readable list, for dry runs. */
  public static List<String> describe(HlsPlan plan) {
    return plan.steps().stream()
        .map(s -> s.id() + (s.dependsOn().isEmpty() ? "" : " ← " + s.dependsOn())
            + (s instanceof PackagingStep.Encode e ? "  [" + e.kind().name().toLowerCase(Locale.ROOT) + "]" : ""))
        .toList();
  }
}
