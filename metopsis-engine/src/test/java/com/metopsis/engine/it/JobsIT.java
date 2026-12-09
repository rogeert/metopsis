package com.metopsis.engine.it;

import com.metopsis.core.testing.TestMedia;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.engine.EngineConfig;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobEvent;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.media.HlsJobs;
import com.metopsis.engine.store.InMemoryJobStore;
import com.metopsis.engine.task.FFmpegTask;
import com.metopsis.engine.task.TaskRegistry;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.hardware.Cpu;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.HlsPlanner;
import com.metopsis.core.media.packaging.HlsRequest;
import com.metopsis.core.media.packaging.PackagingStrategy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class JobsIT {

  private static EngineConfig config() {
    return EngineConfig.defaults()
        .withPool("default", 4)
        .withPool("cpu", 3)
        .withPollInterval(Duration.ofMillis(100))
        .withShutdownGrace(Duration.ofSeconds(1));
  }

  @Test
  void packagesHlsAsAJobGraphWithParallelRenditions() throws Exception {
    Path out = TestMedia.workDir().resolve("hls-jobs");
    HlsPlan plan =
        HlsPlanner.plan(
            TestMedia.ffprobe().probe(TestMedia.sample()),
            HlsRequest.of(TestMedia.sample(), out)
                .withHardware(new Cpu(EncoderSpeed.FAST))
                .withSegmentDuration(Duration.ofSeconds(2))
                .withStrategy(PackagingStrategy.PER_RENDITION));
    List<String> events = new CopyOnWriteArrayList<>();

    try (JobEngine engine =
        JobEngine.start(config(), new InMemoryJobStore(), TaskRegistry.withBuiltIns(TestMedia.ffmpeg()))) {
      engine.addListener(e -> events.add(e.type() + " " + e.job().spec().labels().get("step")));
      List<Job> jobs =
          engine.submit(
              HlsJobs.graph(plan, "sample", HlsJobs.Options.defaults(), TestMedia.binary().capabilities()));

      List<Job> done = new java.util.ArrayList<>();
      for (Job j : jobs) {
        done.add(engine.whenTerminal(j.id()).get(120, TimeUnit.SECONDS));
      }
      done.forEach(j -> assertEquals(JobStatus.SUCCEEDED, j.status(), j.spec().name() + ": " + j.error()));

      Job master = done.stream().filter(j -> "master".equals(j.spec().labels().get("step"))).findFirst().orElseThrow();
      Instant masterStart = master.startedAt().orElseThrow();
      done.stream()
          .filter(j -> j != master)
          .forEach(j -> assertTrue(!j.finishedAt().orElseThrow().isAfter(masterStart), "master must start after " + j.spec().name()));
      assertTrue(
          done.stream().filter(j -> j.spec().pool().equals("cpu")).count() == plan.video().size(),
          "video renditions run in the cpu pool");
    }

    String text = Files.readString(out.resolve("master.m3u8"));
    assertTrue(text.contains("RESOLUTION=1280x720") && text.contains("RESOLUTION=640x360"), text);
    assertTrue(events.stream().anyMatch(e -> e.startsWith("job-progress video-")), events.toString());
  }

  @Test
  void cancellingAGroupStopsFfmpegProcesses() throws Exception {
    FFmpegCommand endless =
        FFmpegCommand.create()
            .global(g -> g.withOverwrite(true))
            .input(Input.lavfi("testsrc2=size=640x360:rate=25").readAtNativeRate())
            .output(Output.to(TestMedia.workDir().resolve("endless-job.mp4")).videoCodec("libx264").option("-preset", "ultrafast"));
    try (JobEngine engine =
        JobEngine.start(config(), new InMemoryJobStore(), TaskRegistry.withBuiltIns(TestMedia.ffmpeg()))) {
      List<JobEvent> progress = new CopyOnWriteArrayList<>();
      engine.addListener(e -> {
        if (e instanceof JobEvent.Progressed) {
          progress.add(e);
        }
      });
      List<Job> jobs =
          engine.submit(
              JobGraph.builder("live")
                  .add("encode", JobSpec.of("endless", FFmpegTask.of(endless)).withPool("cpu"))
                  .add("after", JobSpec.of("after", FFmpegTask.of(endless)).withPool("cpu"), "encode")
                  .build());
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
      while (progress.isEmpty() && System.nanoTime() < deadline) {
        Thread.sleep(50);
      }
      assertTrue(!progress.isEmpty(), "ffmpeg should report progress");
      assertTrue(ffmpegChildren() > 0);

      assertEquals(2, engine.cancelGroup("live"));
      assertEquals(JobStatus.CANCELLED, engine.whenTerminal(jobs.get(0).id()).get(30, TimeUnit.SECONDS).status());
      assertEquals(JobStatus.CANCELLED, engine.whenTerminal(jobs.get(1).id()).get(30, TimeUnit.SECONDS).status());
      assertEquals(0L, ffmpegChildren(), "no ffmpeg process may survive a cancel");
    }
  }

  /** Counts {@code ffmpeg} / {@code ffmpeg.exe} descendants, shims (e.g. Chocolatey's) included. */
  private static long ffmpegChildren() {
    return ProcessHandle.current().descendants()
        .filter(ProcessHandle::isAlive)
        .filter(p -> p.info().command().map(JobsIT::isFfmpeg).orElse(false))
        .count();
  }

  private static boolean isFfmpeg(String command) {
    Path name = Path.of(command).getFileName();
    return name != null && name.toString().toLowerCase(Locale.ROOT).matches("ffmpeg(\\.exe)?");
  }
}
