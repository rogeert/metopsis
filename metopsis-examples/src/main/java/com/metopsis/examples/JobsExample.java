package com.metopsis.examples;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.jobs.EngineConfig;
import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobEngine;
import com.metopsis.jobs.JobEvent;
import com.metopsis.jobs.media.HlsJobs;
import com.metopsis.jobs.store.InMemoryJobStore;
import com.metopsis.jobs.task.TaskRegistry;
import com.metopsis.media.packaging.HlsPlan;
import com.metopsis.media.packaging.HlsPlanner;
import com.metopsis.media.packaging.HlsRequest;
import com.metopsis.media.packaging.PackagingStrategy;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Packages one or more titles through the job engine: every rendition is a job, renditions encode
 * in parallel within the {@code cpu} pool, the master playlist waits for all of them. Ctrl+C hands
 * running jobs back and stops FFmpeg cleanly.
 *
 * <p>Usage: {@code JobsExample <output root> <input>...}
 */
public final class JobsExample {

  private JobsExample() {}

  public static void main(String[] args) throws Exception {
    if (args.length < 2) {
      System.err.println("Usage: JobsExample <output root> <input>...");
      System.exit(2);
    }
    FFmpegBinary binary = FFmpegBinary.locate();
    FFmpeg ffmpeg = FFmpeg.of(binary);
    Path root = Path.of(args[0]);

    EngineConfig config = EngineConfig.defaults().withPool("cpu", 2).withPool("default", 4);
    try (JobEngine engine = JobEngine.start(config, new InMemoryJobStore(), TaskRegistry.withBuiltIns(ffmpeg))) {
      Runtime.getRuntime().addShutdownHook(Thread.ofPlatform().unstarted(engine::close));
      engine.addListener(JobsExample::print);

      List<Job> masters = new java.util.ArrayList<>();
      for (int i = 1; i < args.length; i++) {
        Path input = Path.of(args[i]);
        String title = input.getFileName().toString().replaceFirst("\\.[^.]+$", "");
        HlsPlan plan =
            HlsPlanner.plan(
                FFprobe.of(binary).probe(input),
                HlsRequest.of(input, root.resolve(title)).withStrategy(PackagingStrategy.PER_RENDITION));
        List<Job> jobs = engine.submit(HlsJobs.graph(plan, title, HlsJobs.Options.defaults(), binary.capabilities()));
        masters.add(jobs.getLast());
      }
      for (Job master : masters) {
        Job done = engine.whenTerminal(master.id()).join();
        System.out.println(done.group().orElse("?") + ": " + done.status());
      }
    }
  }

  private static void print(JobEvent event) {
    Job job = event.job();
    String step = job.spec().labels().getOrDefault("step", job.spec().name());
    String group = job.group().orElse("");
    switch (event) {
      case JobEvent.Progressed p ->
          System.out.printf(Locale.ROOT, "%-12s %-18s %5.1f%% %s%n", group, step,
              job.progress().flatMap(pr -> pr.percent().isPresent() ? java.util.Optional.of(pr.percent().getAsDouble()) : java.util.Optional.empty()).orElse(0.0),
              job.progress().flatMap(pr -> pr.detail()).orElse(""));
      case JobEvent.Failed f -> System.out.printf("%-12s %-18s FAILED: %s%n", group, step, job.error().orElse(""));
      case JobEvent.Retrying r -> System.out.printf("%-12s %-18s retry: %s%n", group, step, job.error().orElse(""));
      default -> System.out.printf("%-12s %-18s %s%n", group, step, event.type().substring(4));
    }
  }
}
