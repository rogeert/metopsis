---
sidebar_position: 2
title: Your first program
---

# Your first program

This program probes a file, then transcodes it to an H.264/AAC MP4 no wider than 1280 pixels, printing
progress as it goes. Run it with two arguments: the source and the target.

```java title="FirstCommand.java"
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.execution.Execution;
import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.ExecutionResult;
import com.metopsis.core.filter.FilterChain;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.probe.ProbeResult;
import java.nio.file.Path;
import java.time.Duration;

public class FirstCommand {
  public static void main(String[] args) throws InterruptedException {
    Path source = Path.of(args[0]);
    Path target = Path.of(args[1]);

    FFmpegBinary binary = FFmpegBinary.locate().requireVersion(FFmpegBinary.MINIMUM_SUPPORTED);
    ProbeResult probe = FFprobe.of(binary).probe(source);
    Duration length = probe.duration().orElseThrow();

    FFmpegCommand command = FFmpegCommand.create()
        .global(g -> g.withOverwrite(true))
        .input(Input.of(source))
        .output(Output.to(target)
            .map(StreamSpecifier.video(0).fromInput(0))
            .map(StreamSpecifier.audio().fromInput(0).asOptional())
            .videoFilter(FilterChain.of(Filters.scale("min(1280,iw)", "-2")))
            .videoCodec("libx264").option("-crf", "21").pixelFormat("yuv420p")
            .audioCodec("aac").audioBitrate("160k"));

    ExecutionOptions options = ExecutionOptions.defaults()
        .withTimeout(Duration.ofHours(2))
        .onProgress(p -> p.percentOf(length).ifPresent(pct -> System.out.printf("%.0f%%%n", pct)));

    try (Execution execution = FFmpeg.of(binary).start(command, options)) {
      switch (execution.await()) {
        case ExecutionResult.Succeeded s -> System.out.println("done in " + s.elapsed());
        case ExecutionResult.Failed f -> System.err.println("exit " + f.exitCode() + ": " + f.errorSummary());
        case ExecutionResult.Cancelled c -> System.err.println("cancelled");
        case ExecutionResult.TimedOut t -> System.err.println("timed out after " + t.timeout());
      }
    }
  }
}
```

What it shows:

- **The command is a value.** `FFmpegCommand`, `Input` and `Output` are immutable. Options belong to the
  input or output they precede, as they do in FFmpeg. Nothing goes through a shell, and the filter
  expression `min(1280,iw)` needs no escaping.
- **Overwriting is explicit.** `withOverwrite(true)` renders `-y`. Without `-y` or `-n`, FFmpeg asks on
  stdin and hangs, so the model always renders one of the two.
- **Streams are mapped explicitly.** `asOptional()` renders `-map 0:a?`, so a file without audio still
  works.
- **`Execution` is `AutoCloseable`.** Leaving the `try` block stops FFmpeg if it is still running, even
  after an exception, so no process is left behind.
- **The result is sealed.** The `switch` covers all four outcomes without a `default`.

When you don't need the `Execution` handle, `FFmpeg.run(command)` does the same in one call:
`ffmpeg.run(command).orThrow()`.
