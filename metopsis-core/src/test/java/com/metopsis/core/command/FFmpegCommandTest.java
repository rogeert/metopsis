package com.metopsis.core.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.metopsis.core.filter.FilterChain;
import com.metopsis.core.filter.FilterGraph;
import com.metopsis.core.filter.Filters;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class FFmpegCommandTest {

  @Test
  void rendersGlobalsThenInputsThenOutputsWithOptionsInFrontOfTheirFile() {
    FFmpegCommand command =
        FFmpegCommand.create()
            .global(g -> g.withOverwrite(true).withLogLevel(LogLevel.WARNING))
            .input(Input.of("in.mkv").seek(Duration.ofMillis(1500)).hardwareAcceleration("cuda"))
            .output(
                Output.to("out.mp4")
                    .map(StreamSpecifier.video(0).fromInput(0))
                    .map(StreamSpecifier.audio().fromInput(0).asOptional())
                    .videoCodec("libx264")
                    .option("-crf", "22")
                    .audioCodec("aac")
                    .audioBitrate("128k"));

    assertEquals(
        List.of(
            "-hide_banner", "-loglevel", "level+warning", "-y",
            "-ss", "1.5", "-hwaccel", "cuda", "-i", "in.mkv",
            "-map", "0:v:0", "-map", "0:a?",
            "-c:v", "libx264", "-crf", "22", "-c:a", "aac", "-b:a", "128k",
            "out.mp4"),
        command.toArguments());
  }

  @Test
  void overwriteIsAlwaysExplicitBecauseFfmpegWouldOtherwisePromptOnStdin() {
    List<String> args =
        FFmpegCommand.create().input(Input.of("a")).output(Output.to("b")).toArguments();
    assertEquals("-n", args.get(3));
  }

  @Test
  void complexFiltergraphSitsBetweenInputsAndOutputs() {
    FFmpegCommand command =
        FFmpegCommand.create()
            .input(Input.of("in.mkv"))
            .filterGraph(
                FilterGraph.of(
                    FilterChain.from("0:v:0").then(Filters.split(2)).to("a", "b"),
                    FilterChain.from("a").then(Filters.scale(1280, -2)).to("v720"),
                    FilterChain.from("b").then(Filters.scale(854, -2)).to("v480")))
            .output(Output.to("720.mp4").mapLabel("v720"))
            .output(Output.to("480.mp4").mapLabel("v480"));

    List<String> args = command.toArguments();
    int fc = args.indexOf("-filter_complex");
    assertEquals("in.mkv", args.get(fc - 1));
    assertEquals(
        "[0:v:0]split=2[a][b];[a]scale=w=1280:h=-2[v720];[b]scale=w=854:h=-2[v480]",
        args.get(fc + 1));
    assertEquals(List.of("-map", "[v720]", "720.mp4", "-map", "[v480]", "480.mp4"), args.subList(fc + 2, args.size()));
  }

  @Test
  void lavfiSourceWithoutFilesIsAValidInput() {
    List<String> args =
        FFmpegCommand.create()
            .input(Input.lavfi("testsrc2=duration=1"))
            .output(Output.discard())
            .toArguments();
    assertEquals(List.of("-f", "lavfi", "-i", "testsrc2=duration=1", "-f", "null", "-"), args.subList(4, args.size()));
  }

  @Test
  void rejectsCommandsThatCannotRun() {
    assertThrows(IllegalStateException.class, () -> FFmpegCommand.create().input(Input.of("a")).toArguments());
    assertThrows(IllegalStateException.class, () -> FFmpegCommand.create().output(Output.to("b")).toArguments());
  }

  @Test
  void commandsAreImmutableValues() {
    FFmpegCommand base = FFmpegCommand.create().input(Input.of("a"));
    FFmpegCommand withOutput = base.output(Output.to("b"));
    assertEquals(0, base.outputs().size());
    assertEquals(1, withOutput.outputs().size());
    assertEquals(withOutput, FFmpegCommand.create().input(Input.of("a")).output(Output.to("b")));
  }

  @Test
  void optionNamesAreValidated() {
    assertThrows(IllegalArgumentException.class, () -> Option.of("crf", "22"));
    assertThrows(IllegalArgumentException.class, () -> Option.of("-c v", "x"));
    assertThrows(NullPointerException.class, () -> Option.of("-crf", null));
  }

  @Test
  void durationsRenderAsDecimalSeconds() {
    assertEquals("0", TimeFormat.seconds(Duration.ZERO));
    assertEquals("90", TimeFormat.seconds(Duration.ofSeconds(90)));
    assertEquals("0.000001", TimeFormat.seconds(Duration.ofNanos(1_000)));
    assertEquals("3723.25", TimeFormat.seconds(Duration.parse("PT1H2M3.25S")));
    assertThrows(IllegalArgumentException.class, () -> TimeFormat.seconds(Duration.ofSeconds(-1)));
  }
}
