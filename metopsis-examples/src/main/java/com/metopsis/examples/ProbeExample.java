package com.metopsis.examples;

import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.OtherStream;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.StreamInfo;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import java.nio.file.Path;

/** Prints a compact description of a media file. Usage: {@code ProbeExample <file>}. */
public final class ProbeExample {

  private ProbeExample() {}

  public static void main(String[] args) throws InterruptedException {
    if (args.length != 1) {
      System.err.println("Usage: ProbeExample <media file>");
      System.exit(2);
    }
    FFmpegBinary binary = FFmpegBinary.locate();
    System.out.println("Using FFmpeg " + binary.version() + " at " + binary.ffmpeg());

    ProbeResult result = FFprobe.of(binary).probe(Path.of(args[0]));
    System.out.printf(
        "%s (%s), %s%n",
        result.format().filename(),
        result.format().formatName(),
        result.duration().map(Object::toString).orElse("unknown duration"));

    for (StreamInfo stream : result.streams()) {
      System.out.println("  #" + stream.index() + " " + describe(stream));
    }
  }

  private static String describe(StreamInfo stream) {
    String codec = stream.header().codecName().orElse("?");
    String language = stream.header().language().map(l -> " [" + l + "]").orElse("");
    return switch (stream) {
      case VideoStream v ->
          "video %s %dx%d %s @ %s fps%s%s"
              .formatted(
                  codec,
                  v.width(),
                  v.height(),
                  v.pixelFormat().orElse("?"),
                  v.frameRate().map(r -> "%.3f".formatted(r.toDouble())).orElse("?"),
                  v.isHdr() ? " HDR" : "",
                  v.isAttachedPicture() ? " (cover art)" : "");
      case AudioStream a ->
          "audio %s %s Hz, %s ch%s"
              .formatted(
                  codec,
                  a.sampleRate().isPresent() ? a.sampleRate().getAsInt() : "?",
                  a.channels().isPresent() ? a.channels().getAsInt() : "?",
                  language);
      case SubtitleStream s ->
          "subtitle %s%s%s".formatted(codec, s.isTextBased() ? " (text)" : " (bitmap)", language);
      case OtherStream o -> o.codecType() + " " + codec;
    };
  }
}
