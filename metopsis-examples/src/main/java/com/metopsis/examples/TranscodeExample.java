package com.metopsis.examples;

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
import java.nio.file.Path;
import java.time.Duration;

/**
 * Transcodes to 720p H.264/AAC MP4 with live progress. Ctrl+C stops FFmpeg gracefully (the output
 * is finalized). Usage: {@code TranscodeExample <input> <output.mp4>}.
 */
public final class TranscodeExample {

  private TranscodeExample() {}

  public static void main(String[] args) throws InterruptedException {
    if (args.length != 2) {
      System.err.println("Usage: TranscodeExample <input> <output.mp4>");
      System.exit(2);
    }
    FFmpegBinary binary = FFmpegBinary.locate();
    Path input = Path.of(args[0]);
    Duration total = FFprobe.of(binary).probe(input).duration().orElse(null);

    FFmpegCommand command =
        FFmpegCommand.create()
            .global(g -> g.withOverwrite(true))
            .input(Input.of(input))
            .output(
                Output.to(Path.of(args[1]))
                    .map(StreamSpecifier.video(0).fromInput(0))
                    .map(StreamSpecifier.audio(0).fromInput(0).asOptional())
                    .videoFilter(FilterChain.of(Filters.scale("min(1280,iw)", "-2")))
                    .videoCodec("libx264")
                    .option("-preset", "medium")
                    .option("-crf", "21")
                    .pixelFormat("yuv420p")
                    .audioCodec("aac")
                    .audioBitrate("160k")
                    .option("-movflags", "+faststart"));

    ExecutionOptions options =
        ExecutionOptions.defaults()
            .withTimeout(Duration.ofHours(6))
            .onProgress(
                p ->
                    System.out.printf(
                        "\r%5.1f%%  %6.1f fps  %s  ETA %s   ",
                        p.percentOf(total).orElse(0),
                        p.fps(),
                        p.speed().isPresent() ? "%.2fx".formatted(p.speed().getAsDouble()) : "  -  ",
                        p.estimatedRemaining(total).map(TranscodeExample::format).orElse("?")));

    try (Execution execution = FFmpeg.of(binary).start(command, options)) {
      Runtime.getRuntime().addShutdownHook(Thread.ofPlatform().unstarted(execution::close));
      ExecutionResult result = execution.await();
      System.out.println();
      switch (result) {
        case ExecutionResult.Succeeded s -> System.out.println("Done in " + format(s.elapsed()));
        case ExecutionResult.Failed f -> System.err.println("FFmpeg failed: " + f.errorSummary());
        case ExecutionResult.Cancelled c -> System.out.println("Cancelled; partial output finalized");
        case ExecutionResult.TimedOut t -> System.err.println("Timed out after " + t.timeout());
      }
    }
  }

  private static String format(Duration d) {
    return "%d:%02d:%02d".formatted(d.toHours(), d.toMinutesPart(), d.toSecondsPart());
  }
}
