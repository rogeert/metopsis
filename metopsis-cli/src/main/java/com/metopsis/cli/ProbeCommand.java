package com.metopsis.cli;

import com.metopsis.core.MetopsisException;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.OtherStream;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.StreamInfo;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

@Command(name = "probe", mixinStandardHelpOptions = true, description = "Show the streams of a media file or URL.")
final class ProbeCommand implements Callable<Integer> {

  @Parameters(index = "0", paramLabel = "INPUT", description = "File path or URL")
  String input;

  PrintStream out = System.out;
  PrintStream err = System.err;

  @Override
  public Integer call() throws InterruptedException {
    try {
      Environment env = Environment.locate();
      boolean url = input.contains("://");
      ProbeResult result = url ? env.ffprobe().probe(input) : env.ffprobe().probe(Path.of(input));
      print(result);
      return ExitCodes.OK;
    } catch (MetopsisException e) {
      err.println("metopsis: " + e.getMessage());
      return ExitCodes.ENVIRONMENT;
    }
  }

  void print(ProbeResult result) {
    out.printf("%s  %s  %s%n", result.format().filename(), result.format().formatName(),
        result.duration().map(Durations::clock).orElse("unknown duration"));
    for (StreamInfo s : result.streams()) {
      out.println("  #" + s.index() + "  " + describe(s));
    }
    result.chapters().forEach(c -> out.printf("  chapter %s  %s%n", Durations.clock(c.start()), c.title().orElse("")));
  }

  static String describe(StreamInfo stream) {
    String codec = stream.header().codecName().orElse("?");
    String language = stream.header().language().map(l -> " [" + l + "]").orElse("");
    String flags = (stream.header().isDefault() ? " default" : "") + (stream.header().isForced() ? " forced" : "");
    return switch (stream) {
      case VideoStream v -> String.format(Locale.ROOT, "video     %-10s %dx%d %s %s fps%s%s%s", codec, v.width(), v.height(),
          v.pixelFormat().orElse("?"), v.frameRate().map(r -> String.format(Locale.ROOT, "%.3f", r.toDouble())).orElse("?"),
          v.isHdr() ? " HDR" : "", v.isInterlaced() ? " interlaced" : "", v.isAttachedPicture() ? " cover-art" : "");
      case AudioStream a -> String.format(Locale.ROOT, "audio     %-10s %s Hz %s ch%s%s", codec,
          a.sampleRate().isPresent() ? a.sampleRate().getAsInt() : "?", a.channels().isPresent() ? a.channels().getAsInt() : "?",
          language, flags);
      case SubtitleStream s -> String.format(Locale.ROOT, "subtitle  %-10s %s%s%s", codec, s.isTextBased() ? "text" : "bitmap", language, flags);
      case OtherStream o -> String.format(Locale.ROOT, "%-9s %s", o.codecType(), codec);
    };
  }
}
