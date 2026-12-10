---
sidebar_position: 6
title: YAML job files
---

# YAML job files

A job file describes a batch of jobs in YAML. Your users (or your UI) can write it, and your application
validates it and turns it into a `JobGraph`. The CLI and the server both use the same two classes:

- **`JobFileParser`** reads text into a `JobFile`. It is strict: unknown keys are reported with "did you
  mean", and every problem is reported at once, with its path.
- **`JobFileCompiler`** probes inputs, plans HLS packages, checks plans against the FFmpeg build, and builds
  the graph.

```java title="JobFiles.java"
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.jobfile.JobFile;
import com.metopsis.engine.jobfile.JobFileCompiler;
import com.metopsis.engine.jobfile.JobFileException;
import com.metopsis.engine.jobfile.JobFileParser;
import com.metopsis.engine.jobfile.Problem;
import com.metopsis.engine.task.TaskRegistry;
import java.nio.file.Path;
import java.util.List;

public class JobFiles {
  public static void main(String[] args) throws Exception {
    FFmpegBinary binary = FFmpegBinary.locate();
    String yaml = """
        apiVersion: metopsis/v1
        kind: JobBatch
        group: heat-1995
        vars:
          in: /media/in
        jobs:
          - id: package
            task:
              type: hls
              input: ${in}/heat.mkv
              output: ${out}/heat
              ladder: standard
              hardware: cpu
        """;

    try (JobEngine engine = JobEngine.builder().tasks(TaskRegistry.withBuiltIns(FFmpeg.of(binary))).pool("cpu", 1).build()) {
      try {
        JobFile file = JobFileParser.relativeTo(Path.of("/media/jobs"))
            .withVariable("out", "/media/hls")         // like --set out=/media/hls
            .parse(yaml, "heat.yaml");
        JobFileCompiler.Compilation compiled = JobFileCompiler.using(FFprobe.of(binary))
            .checking(binary.capabilities())             // refuse plans this FFmpeg build cannot run
            .keyStore(Path.of("/srv/keys"))              // only needed for encryption: aes-128
            .compile(file);                              // probes inputs, plans, builds the job graph
        compiled.plans().forEach((job, plan) -> JobFileCompiler.describe(plan).forEach(System.out::println));
        List<Job> jobs = engine.submit(compiled.graph());
        engine.whenDone(jobs.getLast().id()).join();
      } catch (JobFileException e) {
        for (Problem p : e.problems()) System.err.println(p.path() + ": " + p.message());   // every problem at once
      }
    }
  }
}
```

## The format

```yaml title="movie.yaml"
# yaml-language-server: $schema=metopsis-v1.schema.json
apiVersion: metopsis/v1
kind: JobBatch
group: movie-4335

vars:
  in: ${env:HOME}/media/in          # or withVariable("in", …) / --set in=…
  out: ${env:HOME}/media/out

defaults:
  priority: 50
  retry: { attempts: 2, backoff: 30s, maxBackoff: 5m }
  labels: { catalogue: films }

jobs:
  - id: movie
    timeout: 4h                     # per attempt
    task:
      type: hls
      input: ${in}/movie.mkv
      output: ${out}/movie
      ladder: standard              # or uhd, or a list of rungs
      codec: h264                   # h264 | hevc | av1
      hardware: cpu                 # cpu | nvenc | vaapi | qsv | videotoolbox
      strategy: per-rendition
      audio: { languages: [ita, eng], bitrate: 128 }
      subtitles: true

  - id: thumbnails
    dependsOn: [movie]
    task: { type: thumbnails, input: "${in}/movie.mkv", output: "${out}/movie/thumbs", every: 10s, width: 320 }
```

| Task type | What it does |
|---|---|
| `hls` | A new package, expanded into one job per plan step. Options: `video: false`, `audio: false`, `subtitles: false`; exact tracks with `video: { track: 2 }` and `audio: { tracks: [1, 3] }`; `encryption: aes-128` |
| `hls-audio` | Adds the audio of a file to an existing package; the master is updated in place |
| `hls-subtitles` | Adds text subtitles (`.srt`, `.ass`, or a file's subtitle tracks) as WebVTT |
| `extract` | One stream to a file of its own, copied or with `codec: aac` |
| `thumbnails` | One image every few seconds |
| `ffmpeg` | Raw arguments, monitored. `-n` is added unless `-y` is given |

### Values and scheduling

- **Variables.** `vars:`, `${env:NAME}`, and `JobFileParser.withVariable(name, value)` are available.
  Relative paths resolve against the directory given to `relativeTo`. In flow style (`{ … }`), quote values
  that contain `${…}`.
- **Scheduling.** `startAt: 2026-12-08T02:00:00+01:00` schedules a job, or the whole batch when it is set in
  `defaults`. `after: [{ group: other-batch, job: package }]` waits for a job of a batch that was submitted
  earlier; implement `JobRefResolver` and pass it with `JobFileCompiler.resolving(..)` to support it.
- **Editor support.** The JSON Schema `metopsis-v1.schema.json` ships in the engine jar under
  `com/metopsis/engine/jobfile/`. Serve it to your UI, or point `yaml-language-server` at it.
- **Safe loading.** YAML 1.2 is read with SnakeYAML Engine's safe loader. `no` stays a string, and no object
  is ever instantiated from the file.

## Showing a dry run

`compile` returns a `Compilation` with three parts:

- `graph()`: the job graph to submit;
- `plans()`: each `hls` job's `HlsPlan`;
- `pools()`: the pools the graph uses.

`JobFileCompiler.describe(plan)` renders a plan as readable lines (renditions, tracks, warnings). Show it
before submitting, as the CLI's `--dry-run` does.
