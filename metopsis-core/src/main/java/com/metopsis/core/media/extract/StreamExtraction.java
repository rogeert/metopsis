package com.metopsis.core.media.extract;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.OtherStream;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.StreamInfo;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.Requirements;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.stream.Collectors;

/**
 * One stream of a source written to a file of its own: an audio track to {@code .mka}, a subtitle
 * track to {@code .srt}, the video to {@code .mkv}. The output's extension picks the container,
 * and the stream is copied when that container can hold it as it is; text subtitles are converted
 * to the extension's format ({@code .srt}, {@code .vtt}, {@code .ass}).
 *
 * <p>What would fail in FFmpeg after minutes, or silently write something unplayable, is refused
 * here with the fix: an image subtitle (PGS, VobSub) cannot become text without OCR, a copy into a
 * container that cannot hold the codec names the extensions that can.
 */
public final class StreamExtraction {

  /** How the stream is written. */
  public enum Codec {
    /** As it is (text subtitles are converted when the extension asks for another format). */
    COPY,
    /** Audio re-encoded to AAC, for players that cannot decode the original (DTS, TrueHD). */
    AAC
  }

  /**
   * @param stream the stream's absolute index in the source, as FFprobe numbers it
   * @param bitrateKbps AAC only; unset: 192 for up to two channels, 384 above
   */
  public record Request(Path input, int stream, Path output, Codec codec, OptionalInt bitrateKbps) {
    public Request {
      Objects.requireNonNull(input, "input");
      Objects.requireNonNull(output, "output");
      Objects.requireNonNull(codec, "codec");
      Objects.requireNonNull(bitrateKbps, "bitrateKbps");
      if (stream < 0) {
        throw new IllegalArgumentException("stream is an index from 0, got " + stream);
      }
      if (bitrateKbps.isPresent() && codec != Codec.AAC) {
        throw new IllegalArgumentException("a bitrate needs codec AAC: a copy keeps the source's");
      }
    }

    public static Request copy(Path input, int stream, Path output) {
      return new Request(input, stream, output, Codec.COPY, OptionalInt.empty());
    }
  }

  /**
   * @param description what happens, for dry runs: {@code stream 2 (ac3 ita) copied into .mka}
   */
  public record Plan(FFmpegCommand command, Requirements requirements, String description) {}

  private StreamExtraction() {}

  /**
   * The extension a stream is best extracted to as a copy: its codec's own file type where there
   * is one ({@code .ac3}, {@code .srt}, {@code .sup}), else Matroska.
   */
  public static String defaultExtension(StreamInfo stream) {
    String codec = stream.header().codecName().orElse("").toLowerCase(Locale.ROOT);
    return switch (stream) {
      case VideoStream v -> "mkv";
      case AudioStream a ->
          switch (codec) {
            case "aac", "alac" -> "m4a";
            case "ac3" -> "ac3";
            case "eac3" -> "eac3";
            case "dts" -> "dts";
            case "truehd" -> "thd";
            case "flac" -> "flac";
            case "opus" -> "opus";
            case "vorbis" -> "ogg";
            case "mp3" -> "mp3";
            default -> "mka";
          };
      case SubtitleStream s ->
          switch (codec) {
            case "subrip", "srt", "mov_text", "text" -> "srt";
            case "ass", "ssa" -> "ass";
            case "webvtt" -> "vtt";
            case "hdmv_pgs_subtitle" -> "sup";
            default -> "mks";
          };
      case OtherStream o -> "bin";
    };
  }

  /**
   * The FFmpeg command writing {@code request}'s stream.
   *
   * @throws MediaPlanningException when the stream does not exist, or cannot be written to the
   *     output's format as asked; the message says what would work
   */
  public static Plan plan(ProbeResult source, Request request) {
    StreamInfo stream =
        source.streams().stream()
            .filter(s -> s.header().index() == request.stream())
            .findFirst()
            .orElseThrow(() -> new MediaPlanningException("the source has no stream " + request.stream() + "; it has " + summary(source)));
    String codec = stream.header().codecName().orElse("unknown").toLowerCase(Locale.ROOT);
    String ext = Container.extensionOf(request.output());
    String what = "stream " + request.stream() + " (" + codec + stream.header().language().map(l -> " " + l).orElse("") + ")";

    Extractor extractor =
        switch (stream) {
          case VideoStream v -> new Extractor.VideoExtractor(v);
          case AudioStream a -> new Extractor.AudioExtractor(a);
          case SubtitleStream s -> new Extractor.SubtitleExtractor(s);
          case OtherStream o -> throw notExtractable(what, o);
        };
    Container container = Container.of(ext);
    Output output = Output.to(request.output()).map(StreamSpecifier.stream(0, request.stream())).format(container.muxer());
    Extractor.Extraction extraction = extractor.extract(output, container, request, codec, what);
    FFmpegCommand command =
        FFmpegCommand.create().global(g -> g.withOverwrite(true)).input(Input.of(request.input())).output(extraction.output());
    return new Plan(command, extraction.requirements(), extraction.description());
  }

  private static MediaPlanningException notExtractable(String what, OtherStream o) {
    return new MediaPlanningException(
        what + (o.codecType().matches("[aeiou].*") ? " is an " : " is a ") + o.codecType() + " stream, not video, audio or subtitles: it cannot be extracted");
  }

  private static String summary(ProbeResult source) {
    return source.streams().isEmpty()
        ? "none"
        : source.streams().stream()
            .map(s -> s.header().index() + " " + kind(s) + " (" + s.header().codecName().orElse("?") + ")")
            .collect(Collectors.joining(", "));
  }

  private static String kind(StreamInfo s) {
    return switch (s) {
      case VideoStream v -> "video";
      case AudioStream a -> "audio";
      case SubtitleStream t -> "subtitles";
      case OtherStream o -> o.codecType();
    };
  }
}
