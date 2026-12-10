---
sidebar_position: 2
title: Running jobs
---

# Running jobs

```java title="EngineBasics.java"
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.RetryPolicy;
import com.metopsis.engine.task.FFmpegTask;
import com.metopsis.engine.task.TaskRegistry;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

public class EngineBasics {
  public static void main(String[] args) throws Exception {
    FFmpeg ffmpeg = FFmpeg.of(FFmpegBinary.locate());

    try (JobEngine engine = JobEngine.builder()
        .tasks(TaskRegistry.withBuiltIns(ffmpeg))
        .pool("cpu", 1)                       // one x264 encode at a time: it uses every core
        .pool("io", 4)
        .shutdownGrace(Duration.ofSeconds(30))
        .build()) {

      FFmpegTask transcode = FFmpegTask.of(FFmpegCommand.create()
          .global(g -> g.withOverwrite(true))
          .input(Input.of(Path.of("/media/in/clip.mov")))
          .output(Output.to(Path.of("/media/out/clip.mp4")).videoCodec("libx264").audioCodec("aac")));
      FFmpegTask poster = FFmpegTask.of(FFmpegCommand.create()
          .global(g -> g.withOverwrite(true))
          .input(Input.of(Path.of("/media/out/clip.mp4")).seek(Duration.ofSeconds(5)))
          .output(Output.to(Path.of("/media/out/clip.png")).option("-frames:v", "1")));

      JobGraph graph = JobGraph.builder("clip-42")
          .add("transcode", JobSpec.of("Transcode clip", transcode)
              .withPool("cpu")
              .withTimeout(Duration.ofHours(1))
              .withRetry(RetryPolicy.attempts(3).withBackoff(Duration.ofSeconds(10), Duration.ofMinutes(5)))
              .withLabel("title", "42"))
          .add("poster", JobSpec.of("Poster frame", poster).withPool("io"), "transcode")   // runs after transcode
          .build();

      List<Job> jobs = engine.submit(graph);
      Job last = engine.whenDone(jobs.getLast().id()).join();
      System.out.println(last.status() == JobStatus.SUCCEEDED ? "done" : "ended " + last.status() + ": " + last.error().orElse(""));
    }
  }
}
```

## Building the engine

```java
JobEngine engine = JobEngine.builder()
    .tasks(TaskRegistry.withBuiltIns(ffmpeg))     // or TaskRegistry.empty().register(...)
    .pool("cpu", 1)                               // name, permits; "default" always exists
    .pool("nvenc", 3)
    .maxFinishedJobs(1000)                        // finished jobs kept in memory
    .logLinesPerJob(500)                          // log tail kept per job
    .agingStep(Duration.ofMinutes(1))             // how fast waiting jobs gain priority
    .progressInterval(Duration.ofSeconds(1))      // at most one Progressed event per job and interval
    .shutdownGrace(Duration.ofSeconds(30))        // how long close() lets running jobs finish
    .build();
```

Size the pools for the hardware, not for throughput:

- **`cpu=1`**, because one x264 ladder already uses every core;
- **`nvenc=3`**, for the card's session limit.

A job without `withPool` goes to `JobSpec.DEFAULT_POOL` (`"default"`).

## Submitting

| Call | What it does |
|---|---|
| `submit(JobSpec)` → `Job` | submits one job |
| `submit(JobGraph)` → `List<Job>` | submits jobs with dependencies, in topological order |
| `resubmit(JobId)` → `Job` | submits a finished job's spec again, as a new job |

```java
JobSpec spec = JobSpec.of("Transcode clip", payload)
    .withPriority(80)                                      // higher runs first
    .withPool("cpu")
    .withTimeout(Duration.ofHours(1))                      // per attempt
    .withRetry(RetryPolicy.attempts(3).withBackoff(Duration.ofSeconds(10), Duration.ofMinutes(5)))
    .withLabel("title", "42")                              // free-form, queryable
    .withStartAt(Instant.parse("2026-12-11T02:00:00Z"));   // not before

JobGraph graph = JobGraph.builder("clip-42")               // the group: one batch of jobs
    .add("transcode", spec)
    .add("poster", posterSpec, "transcode")                // depends on transcode
    .build();
```

- **Dependencies.** A job whose dependency fails or is cancelled is `SKIPPED`, and so are the jobs that
  depend on it.
- **Scheduled starts.** A job with dependencies and a `startAt` starts at the later of the two.
- **Snapshots.** `submit()` returns snapshots taken at submission. A root job may already be `RUNNING` by
  the time you read them.

## Waiting, querying, cancelling

```java
Job done = engine.whenDone(job.id()).join();             // CompletableFuture<Job>, completes on any final state
Optional<Job> now = engine.find(job.id());
List<Job> active = engine.query(JobQuery.active().withGroup("clip-42"));
List<Job> titled = engine.query(JobQuery.all().withLabel("title", "42").withLimit(50));
List<JobLogLine> log = engine.log(job.id(), 0);           // lines after sequence 0
engine.pools();                                           // permits used per pool

engine.cancel(job.id());                                  // true if it was not finished yet
engine.cancelGroup("clip-42");                            // number of jobs cancelled
```

## Cancellation, timeouts and shutdown

- **Cancel** interrupts the job's thread. A running FFmpeg is stopped gracefully: `q`, then SIGTERM, then
  kill.
- **A timeout** does the same for the current attempt. The retry policy then decides what happens next.
- **`close()`** proceeds in three steps:
  1. It stops accepting jobs.
  2. It lets running jobs finish within `shutdownGrace`, then interrupts them.
  3. It marks every unfinished job (waiting, queued or running) `FAILED` with "engine stopped before the
     job finished", and delivers those events to every listener before it returns.
- **Use try-with-resources,** or `destroyMethod = "close"` in Spring.
