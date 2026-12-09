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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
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

  private static final Set<String> TEXT_FORMATS = Set.of("srt", "vtt", "ass", "ssa");
  private static final Map<String, String> TEXT_ENCODERS = Map.of("srt", "srt", "vtt", "webvtt", "ass", "ass", "ssa", "ass");
  private static final Set<String> MATROSKA = Set.of("mkv", "mka", "mks");

  /**
   * The muxer of each extension, always passed with {@code -f}: FFmpeg cannot pick one for {@code
   * .mks}, and picks {@code ipod} for {@code .m4a}, which takes fewer codecs than {@code mp4}.
   */
  private static final Map<String, String> MUXERS =
      Map.ofEntries(
          Map.entry("mkv", "matroska"), Map.entry("mka", "matroska"), Map.entry("mks", "matroska"),
          Map.entry("mp4", "mp4"), Map.entry("m4a", "ipod"), Map.entry("m4v", "ipod"), Map.entry("mov", "mov"),
          Map.entry("webm", "webm"), Map.entry("ts", "mpegts"), Map.entry("h264", "h264"), Map.entry("264", "h264"),
          Map.entry("hevc", "hevc"), Map.entry("h265", "hevc"), Map.entry("ac3", "ac3"), Map.entry("eac3", "eac3"),
          Map.entry("ec3", "eac3"), Map.entry("dts", "dts"), Map.entry("thd", "truehd"), Map.entry("flac", "flac"),
          Map.entry("opus", "opus"), Map.entry("ogg", "ogg"), Map.entry("oga", "ogg"), Map.entry("mp3", "mp3"),
          Map.entry("aac", "adts"), Map.entry("srt", "srt"), Map.entry("vtt", "webvtt"), Map.entry("ass", "ass"),
          Map.entry("ssa", "ass"), Map.entry("sup", "sup"));

  /**
   * Codecs a container takes as a copy, as measured with FFmpeg 8.0 (see {@code ExtractIT});
   * containers missing here take none, Matroska takes all. TrueHD in MP4 is experimental.
   */
  private static final Map<String, Set<String>> AUDIO_COPY =
      Map.ofEntries(
          Map.entry("m4a", Set.of("aac", "alac", "ac3")),
          Map.entry("mp4", Set.of("aac", "alac", "ac3", "eac3", "mp3", "opus", "flac", "dts")),
          Map.entry("mov", Set.of("aac", "alac", "ac3", "eac3", "mp3", "dts")),
          Map.entry("ac3", Set.of("ac3")),
          Map.entry("eac3", Set.of("eac3")),
          Map.entry("ec3", Set.of("eac3")),
          Map.entry("dts", Set.of("dts")),
          Map.entry("thd", Set.of("truehd")),
          Map.entry("flac", Set.of("flac")),
          Map.entry("opus", Set.of("opus")),
          Map.entry("ogg", Set.of("opus", "vorbis", "flac")),
          Map.entry("oga", Set.of("opus", "vorbis", "flac")),
          Map.entry("mp3", Set.of("mp3")),
          Map.entry("aac", Set.of("aac")));
  private static final Set<String> AAC_CONTAINERS = Set.of("m4a", "mp4", "mov", "mka", "mkv", "aac");
  private static final Map<String, Set<String>> VIDEO_COPY =
      Map.of(
          "mp4", Set.of("h264", "hevc", "av1", "mpeg4", "vp9"),
          "m4v", Set.of("h264", "mpeg4"),
          "mov", Set.of("h264", "hevc", "prores", "mpeg4"),
          "webm", Set.of("vp8", "vp9", "av1"),
          "ts", Set.of("h264", "hevc", "mpeg2video"),
          "h264", Set.of("h264"),
          "264", Set.of("h264"),
          "hevc", Set.of("hevc"),
          "h265", Set.of("hevc"));
  /** Image subtitles Matroska can hold as they are. */
  private static final Set<String> MATROSKA_SUBTITLES =
      Set.of("subrip", "ass", "ssa", "webvtt", "hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle");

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
    String ext = extension(request.output());
    String what = "stream " + request.stream() + " (" + codec + stream.header().language().map(l -> " " + l).orElse("") + ")";

    if (stream instanceof OtherStream o) {
      throw notExtractable(what, o);
    }
    String muxer = MUXERS.get(ext);
    if (muxer == null) {
      throw new MediaPlanningException("." + ext + " is not a format Metopsis extracts to; use one of " + list(MUXERS.keySet()));
    }
    Output output = Output.to(request.output()).map(StreamSpecifier.stream(0, request.stream())).format(muxer);
    Requirements requirements = Requirements.none();
    String description;
    switch (stream) {
      case VideoStream v -> {
        requireCopy(request, "video");
        if (v.isAttachedPicture()) {
          throw new MediaPlanningException(what + " is cover art, not a video track");
        }
        requireContainer(VIDEO_COPY, ext, codec, what, "video");
        output = output.videoCodec("copy");
        if (codec.equals("hevc") && Set.of("mp4", "mov").contains(MUXERS.get(ext))) {
          // Apple players play HEVC in MP4 only as hvc1; a copy keeps the source's hev1 otherwise
          output = output.option("-tag:v", "hvc1");
        }
        description = what + " copied into ." + ext;
      }
      case AudioStream a -> {
        if (request.codec() == Codec.AAC) {
          if (!AAC_CONTAINERS.contains(ext)) {
            throw new MediaPlanningException("AAC goes into " + list(AAC_CONTAINERS) + ", not ." + ext);
          }
          int kbps = request.bitrateKbps().orElse(a.channels().orElse(2) > 2 ? 384 : 192);
          output = output.audioCodec("aac").audioBitrate(kbps + "k");
          requirements = requirements.withEncoder("aac");
          description = what + " encoded to AAC " + kbps + " kb/s in ." + ext;
        } else {
          requireContainer(AUDIO_COPY, ext, codec, what, "audio");
          output = output.audioCodec("copy");
          description = what + " copied into ." + ext;
        }
      }
      case SubtitleStream s -> {
        requireCopy(request, "subtitles");
        if (TEXT_FORMATS.contains(ext)) {
          if (!s.isTextBased()) {
            throw new MediaPlanningException(
                what + " is an image subtitle: turning it into ." + ext + " needs OCR, which Metopsis does not do; extract it to "
                    + (codec.equals("hdmv_pgs_subtitle") ? ".sup or .mks" : ".mks"));
          }
          String encoder = TEXT_ENCODERS.get(ext);
          output = output.subtitleCodec(encoder);
          requirements = requirements.withEncoder(encoder);
          description = what + " written as ." + ext;
        } else if (ext.equals("sup")) {
          if (!codec.equals("hdmv_pgs_subtitle")) {
            throw new MediaPlanningException(".sup holds PGS subtitles only; " + what + " goes into " + (s.isTextBased() ? ".srt, .vtt, .ass or .mks" : ".mks"));
          }
          output = output.subtitleCodec("copy");
          description = what + " copied into .sup";
        } else if (MATROSKA.contains(ext)) {
          if (MATROSKA_SUBTITLES.contains(codec)) {
            output = output.subtitleCodec("copy");
            description = what + " copied into ." + ext;
          } else if (s.isTextBased()) {
            output = output.subtitleCodec("srt");
            requirements = requirements.withEncoder("srt");
            description = what + " converted to SubRip in ." + ext;
          } else {
            throw new MediaPlanningException(what + " cannot be stored in Matroska");
          }
        } else {
          throw new MediaPlanningException("subtitles go into .srt, .vtt, .ass, .sup (PGS) or .mks, not ." + ext);
        }
      }
      case OtherStream o -> throw notExtractable(what, o);
    }
    FFmpegCommand command = FFmpegCommand.create().global(g -> g.withOverwrite(true)).input(Input.of(request.input())).output(output);
    return new Plan(command, requirements, description);
  }

  private static MediaPlanningException notExtractable(String what, OtherStream o) {
    return new MediaPlanningException(
        what + (o.codecType().matches("[aeiou].*") ? " is an " : " is a ") + o.codecType() + " stream, not video, audio or subtitles: it cannot be extracted");
  }

  private static void requireCopy(Request request, String kind) {
    if (request.codec() != Codec.COPY) {
      throw new MediaPlanningException("codec " + request.codec().name().toLowerCase(Locale.ROOT) + " is for audio; " + kind + " is copied");
    }
  }

  private static void requireContainer(Map<String, Set<String>> table, String ext, String codec, String what, String kind) {
    if (MATROSKA.contains(ext)) {
      return;
    }
    Set<String> codecs = table.get(ext);
    if (codecs == null || !codecs.contains(codec)) {
      List<String> fits =
          table.entrySet().stream().filter(e -> e.getValue().contains(codec)).map(e -> "." + e.getKey()).sorted().collect(Collectors.toList());
      fits.add(kind.equals("video") ? ".mkv" : ".mka");
      throw new MediaPlanningException(
          what + " cannot be copied into ." + ext + "; it fits " + String.join(", ", fits)
              + (kind.equals("audio") ? ", or set codec: aac to re-encode it" : ""));
    }
  }

  private static String extension(Path output) {
    String name = output.getFileName() == null ? "" : output.getFileName().toString();
    int dot = name.lastIndexOf('.');
    if (dot <= 0 || dot == name.length() - 1) {
      throw new MediaPlanningException("the output " + output + " needs an extension (.mka, .srt, ...): it picks the format");
    }
    return name.substring(dot + 1).toLowerCase(Locale.ROOT);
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

  private static String list(Set<String> extensions) {
    return extensions.stream().sorted().map(e -> "." + e).collect(Collectors.joining(", "));
  }
}
