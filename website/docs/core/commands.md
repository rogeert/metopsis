---
sidebar_position: 2
title: Commands and execution
---

# Commands and execution

## Building a command

```java
FFmpegCommand command = FFmpegCommand.create()
    .global(g -> g.withOverwrite(true))                         // -y  (false renders -n)
    .input(Input.of(source).seek(Duration.ofSeconds(30)))       // -ss 30 -i source
    .output(Output.to(target)
        .map(StreamSpecifier.video(0).fromInput(0))             // -map 0:v:0
        .map(StreamSpecifier.audio().fromInput(0).asOptional()) // -map 0:a?
        .videoFilter(FilterChain.of(Filters.scale("min(1280,iw)", "-2")))
        .videoCodec("libx264").option("-crf", "21").pixelFormat("yuv420p")
        .audioCodec("aac").audioBitrate("160k"));
```

- `Input.lavfi("testsrc2=size=1280x720:rate=25")` opens a filter source, which is useful in tests.
- `Input.option(name, value)` and `Output.option(name, value)` cover any option without a method of its
  own. Each option is rendered before the file it belongs to.
- `FFmpegCommand.filterGraph(FilterGraph)` renders `-filter_complex`. FFmpeg's two in-process escaping
  levels are applied for you.
- `ffmpeg.commandLine(command)` returns the rendered arguments, for logging or a dry run.

## Running it

| Call | Returns | Use it |
|---|---|---|
| `ffmpeg.run(command)` | `ExecutionResult`, blocking | in most cases |
| `ffmpeg.run(command, options)` | `ExecutionResult`, blocking | with a timeout or callbacks |
| `ffmpeg.start(command, options)` | `Execution` (`AutoCloseable`) | when you need `cancel()`, `pid()` or `onExit()` |
| `ffmpeg.runArguments(list)` / `startArguments(list)` | as above | for raw arguments from elsewhere. Metopsis adds `-hide_banner`, a log level it can parse, and `-n` unless `-y` or `-n` is already there |

```java
ExecutionOptions options = ExecutionOptions.defaults()
    .withTimeout(Duration.ofHours(2))               // ends as TimedOut; FFmpeg is stopped
    .withGracePeriod(Duration.ofSeconds(10))        // between q, SIGTERM and kill
    .onProgress(p -> p.percentOf(length).ifPresent(bar::set))
    .onLog(line -> audit.add(line));

try (Execution execution = ffmpeg.start(command, options)) {
  cancelButton.onClick(execution::cancel);
  ExecutionResult result = execution.await();
}
```

## Handling the result

`ExecutionResult` is sealed. Switch over it, or call `orThrow()` to turn anything but success into an
exception.

```java
switch (execution.await()) {
  case ExecutionResult.Succeeded s -> log.info("done in {}", s.elapsed());
  case ExecutionResult.Failed f -> log.warn("exit {}: {}", f.exitCode(), f.errorSummary());
  case ExecutionResult.Cancelled c -> log.info("cancelled");
  case ExecutionResult.TimedOut t -> log.warn("timed out after {}", t.timeout());
}
```

`Failed.errorSummary()` holds the last error lines FFmpeg logged, which usually state the actual reason.

## Checking the FFmpeg build first

```java
FFmpegBinary binary = FFmpegBinary.locate();
var capabilities = binary.capabilities();   // encoders, filters and hwaccels of this build
```

Plans carry `Requirements`: the encoders and filters they need. `requirements.requireSatisfiedBy(capabilities)`
fails before any work starts, for example on a build without `libx264` or `h264_nvenc`.
