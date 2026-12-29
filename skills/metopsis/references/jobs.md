# Jobs

`JobEngine` runs a few jobs at once and queues the others. Types are in `com.metopsis.engine`. A job runs an `FFmpegCommand`, a recipe, an `HlsPackage` or `SeekBarPreviews`.

The examples use one engine for the whole application:

```java
FFmpeg ffmpeg = FFmpeg.find();
MediaInfo info = ffmpeg.probe(Path.of("input.mp4"));

JobEngine engine = JobEngine.create(ffmpeg, EngineSettings.defaults()
        .withMaxRunning(2)
        .withKeptFinished(100));
```

These are the defaults. Encoding uses all processor cores, so more jobs at once are rarely faster.

## Submitting

```java
FFmpegCommand command = FFmpegCommand.of(
        Input.of(Path.of("input.mp4")),
        Output.of(Path.of("job.mp4")).videoCodec(VideoCodec.H264).audioCodec(AudioCodec.AAC));

Job convert = engine.submit(JobRequest.of("Convert input.mp4", command)
        .withKey(new JobKey("video-42"))
        .withPriority(JobPriority.HIGH)
        .withRetries(3, Duration.ofMinutes(1))
        .withTimeLimit(Duration.ofHours(2)));

Job thumbnail = engine.submit(JobRequest.of("Thumbnail", Recipes.thumbnail(info, Path.of("job.jpg")))
        .withDependencies(convert));
```

- `withKey`: your own ID. `submit` throws an `IllegalArgumentException` if a job with this key hasn't ended.
- `withRetries`: further attempts, and the pause before each. Files of the failed attempt are deleted first, unless `overwrite()` is set.
- `withTimeLimit`: running time only, without waiting. The job normally ends as `STOPPED`, or as `ABORTED` if FFmpeg doesn't finish in 10 seconds, with `StopReason.TIME_LIMIT`. It isn't tried again.
- `withDependencies`: starts after these jobs have completed. If one doesn't, this job is `CANCELLED`. A second call replaces the first.
- `withGraphicsCard`: says that the job uses the graphics card. With `EngineSettings.withMaxOnGraphicsCard(int)`, such jobs have a limit of their own and don't count against `maxRunning`. Pass `encoder.usesGraphicsCard()`.
- FFmpeg takes a lost connection for the end of the input. Add `.option("-xerror")` to the command to make it a failure.

## Results

```java
JobSnapshot result = thumbnail.await();

switch (result.state()) {
    case COMPLETED -> System.out.println("Done");
    case FAILED -> System.err.println(result.failure().orElseThrow().message());
    case CANCELLED, STOPPED, ABORTED -> System.out.println("Ended early: " + result.stopReason().orElseThrow());
    case QUEUED, RUNNING, STOPPING -> throw new IllegalStateException("await returns after the end");
}
```

`await()` doesn't throw if the job failed. `await(Duration)` returns an empty `Optional` if the job is still going.

| State | Meaning |
| --- | --- |
| `QUEUED` | Waits for its turn, a dependency, the start of FFmpeg or the next attempt |
| `RUNNING`, `STOPPING` | FFmpeg runs, or is asked to stop |
| `COMPLETED` | Finished |
| `STOPPED` | Stopped early; the output is shorter, but playable |
| `ABORTED` | Stopped early; the output may be unusable |
| `CANCELLED` | Never ran, or was stopped between two attempts |
| `FAILED` | FFmpeg failed or couldn't start |

`state().isFinished()` is true for the last five.

## Following jobs

A listener gets every change of state and the progress of all jobs. It runs on its own thread, so it can write to a database.

```java
engine.addListener(job -> {
    String percent = job.progress()
            .filter(progress -> progress.percent().isPresent())
            .map(progress -> "%.0f %%".formatted(progress.percent().getAsDouble()))
            .orElse("");
    System.out.println(job.name() + " " + job.state() + " " + percent);
});
```

`progress.timeLeft()` is there too. Most recipes and HLS packages know their length; pictures and previews have none. For other commands, call `command.expectedLength(duration)` before submitting, with the length of what is written; without it, both are empty. FFmpeg 7 and 8 report the time of the stream that is furthest behind: there, both are empty if a command chooses subtitles or a whole input, and too low if a track ends early.

`JobSnapshot` has `id()`, `key()`, `name()`, `state()`, `progress()`, `failure()`, `errors()`, `stopReason()`, `failedAttempts()`, `dependencies()`, `submittedAt()`, `startedAt()` and `finishedAt()`.

Add listeners before the first `submit`. For a web page, use `engine.snapshots()` or `job.snapshot()`; both return at once. Don't call `await()` in a web request.

`job.attempts()` has the command and FFmpeg's log of the last 5 attempts.

## Finding and stopping

```java
engine.find(new JobKey("video-42")).ifPresent(Job::stop);
engine.stopAll();     // the engine still takes new jobs
engine.close();       // stops all jobs and waits for them; at the end of the application
```

`find` also takes a `JobId`, the number that the engine gives (`job.id()`). It starts at 1 in every engine, so save a `JobKey` instead.

A running job that is stopped has 10 seconds to finish its file. Jobs don't keep the program alive: call `await()` before `main` returns.

## Saving jobs in a database

Jobs are only in memory. To keep them over a restart, the application saves its own description of the work, not the `Job`:

1. Save a row with the input, the output, the kind of work and the state `QUEUED`.
2. Submit with the row's ID as the `JobKey`, and a `TaskSource` that builds the task from the row. It is called when the job's turn comes, on a thread of its own, and may probe.
3. Update the row in a listener.
4. After a restart, submit all rows again that hadn't finished. The output of a run that was cut off still exists, so the task needs `overwrite()`.
5. If the application was killed, its FFmpeg can still be writing. When a row becomes `RUNNING`, save `engine.find(job.id()).flatMap(Job::process)`: the ID, and the start time as text. Submit the row again only when `ProcessHandle.of(id)` is empty or has another `info().startInstant()`. An `HlsPackage` checks this itself: its job fails while the old FFmpeg writes.
6. If several instances of the application run, let only one take a row, for example with `UPDATE ... SET owner = ? WHERE id = ? AND owner IS NULL`.

```java
record Conversion(long id, Path input, Path output) {}
```

```java
Job submit(Conversion row) {
    return engine.submit(JobRequest.of("Convert " + row.input().getFileName(), () -> {
                MediaInfo media = ffmpeg.probe(row.input());
                return HlsPackage.of(media, row.output()).overwrite();
            })
            .withKey(new JobKey(Long.toString(row.id()))));
}
```

A `TaskSource` can throw: the job then fails, or is tried again if it has retries. A `CancellationException` cancels it. Don't wait for another job in there; use `withDependencies`.

In the listener, `StopReason.ENGINE_CLOSED` means that the application shut down, not that a user stopped the job. Keep such rows as `QUEUED` to continue after the restart:

```java
boolean runAgain(JobSnapshot job) {
    return job.stopReason().filter(reason -> reason == StopReason.ENGINE_CLOSED).isPresent();
}
```
