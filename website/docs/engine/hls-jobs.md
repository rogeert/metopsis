---
sidebar_position: 5
title: HLS through the engine
---

# HLS through the engine

An `HlsPlan` is a DAG of steps. `HlsJobs.graph` turns it into a `JobGraph`, with one job per step in the
plan's order, so packaging gets the engine's pools, retries, timeouts, cancellation and listeners:

```java title="HlsThroughEngine.java"
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.core.media.hardware.HardwareProfile;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.HlsPlanner;
import com.metopsis.core.media.packaging.HlsRequest;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.RetryPolicy;
import com.metopsis.engine.hls.HlsJobs;
import com.metopsis.engine.task.TaskRegistry;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

public class HlsThroughEngine {
  public static void main(String[] args) throws Exception {
    FFmpegBinary binary = FFmpegBinary.locate();
    Path source = Path.of("/media/in/heat.mkv");

    HlsPlan plan = HlsPlanner.plan(FFprobe.of(binary).probe(source),
        HlsRequest.of(source, Path.of("/media/hls/heat")).withHardware(HardwareProfile.nvenc()));

    try (JobEngine engine = JobEngine.builder()
        .tasks(TaskRegistry.withBuiltIns(FFmpeg.of(binary)))
        .pool("nvenc", 3)                       // video steps go to the pool named after the hardware profile
        .build()) {
      // one job per plan step, ordered as the plan says; the master playlist is written last
      List<Job> jobs = engine.submit(HlsJobs.graph(plan, "heat-1995",
          HlsJobs.Options.defaults().withRetry(RetryPolicy.attempts(2)).withTimeout(Duration.ofHours(3)).withLabel("title", "heat")));
      jobs.forEach(j -> System.out.println(j.spec().name() + " in pool " + j.spec().pool()));
      engine.whenDone(jobs.getLast().id()).join();
    }
  }
}
```

- **Video steps** go to the pool named after the hardware profile (`cpu`, `nvenc`, `vaapi`, `qsv`,
  `videotoolbox`). `Options.withVideoPool(name)` overrides that. Other steps go to the default pool.
- **Strategy.** With `PackagingStrategy.PER_RENDITION`, each rendition is its own job, so renditions encode
  in parallel up to the pool's permits. With `SINGLE_PASS`, one job decodes once and writes every
  rendition.
- **The master playlist** is written by the last job, after every encode has succeeded. If an encode fails,
  the master job is skipped, and no master points at missing renditions.
- **Encrypted plans** start with a `write-key` job, before the encodes.
- **Options:**
  - `withRetry(RetryPolicy)` and `withTimeout(Duration)`, per attempt and per encode step;
  - `withPriority(int)`;
  - `withLabel(key, value)`, which is applied to every job of the graph.
