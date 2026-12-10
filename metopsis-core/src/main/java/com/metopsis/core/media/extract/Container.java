package com.metopsis.core.media.extract;

import com.metopsis.core.media.MediaPlanningException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The file format an extracted stream goes into, picked by the output's extension, and what it can
 * hold as a copy.
 *
 * @param extension lower case, without the dot: {@code mka}
 * @param muxer the FFmpeg muxer, always passed with {@code -f}: FFmpeg cannot pick one for {@code
 *     .mks}, and picks {@code ipod} for {@code .m4a}, which takes fewer codecs than {@code mp4}
 */
record Container(String extension, String muxer) {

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

  static final Set<String> AAC_CONTAINERS = Set.of("m4a", "mp4", "mov", "mka", "mkv", "aac");
  private static final Set<String> MATROSKA = Set.of("mkv", "mka", "mks");
  private static final Map<String, String> TEXT_ENCODERS = Map.of("srt", "srt", "vtt", "webvtt", "ass", "ass", "ssa", "ass");

  /** The extension of {@code output}, which picks the format. */
  static String extensionOf(Path output) {
    String name = output.getFileName() == null ? "" : output.getFileName().toString();
    int dot = name.lastIndexOf('.');
    if (dot <= 0 || dot == name.length() - 1) {
      throw new MediaPlanningException("the output " + output + " needs an extension (.mka, .srt, ...): it picks the format");
    }
    return name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  /** @throws MediaPlanningException naming the extensions Metopsis extracts to */
  static Container of(String extension) {
    String muxer = MUXERS.get(extension);
    if (muxer == null) {
      throw new MediaPlanningException("." + extension + " is not a format Metopsis extracts to; use one of " + list(MUXERS.keySet()));
    }
    return new Container(extension, muxer);
  }

  boolean isMatroska() {
    return MATROSKA.contains(extension);
  }

  /** The subtitle encoder of a text format ({@code .srt}, {@code .vtt}, {@code .ass}); empty for others. */
  Optional<String> textEncoder() {
    return Optional.ofNullable(TEXT_ENCODERS.get(extension));
  }

  boolean takesAac() {
    return AAC_CONTAINERS.contains(extension);
  }

  /** MP4 and QuickTime: Apple players need HEVC tagged {@code hvc1} there. */
  boolean isAppleMp4() {
    return muxer.equals("mp4") || muxer.equals("mov");
  }

  /** @throws MediaPlanningException naming the containers that do take it, as a copy */
  void requireAudioCopy(String codec, String what) {
    requireCopy(AUDIO_COPY, codec, what, ".mka", ", or set codec: aac to re-encode it");
  }

  /** @throws MediaPlanningException naming the containers that do take it, as a copy */
  void requireVideoCopy(String codec, String what) {
    requireCopy(VIDEO_COPY, codec, what, ".mkv", "");
  }

  private void requireCopy(Map<String, Set<String>> table, String codec, String what, String matroska, String advice) {
    if (isMatroska() || table.getOrDefault(extension, Set.of()).contains(codec)) {
      return;
    }
    List<String> fits =
        table.entrySet().stream().filter(e -> e.getValue().contains(codec)).map(e -> "." + e.getKey()).sorted().collect(Collectors.toCollection(ArrayList::new));
    fits.add(matroska);
    throw new MediaPlanningException(what + " cannot be copied into ." + extension + "; it fits " + String.join(", ", fits) + advice);
  }

  static String list(Set<String> extensions) {
    return extensions.stream().sorted().map(e -> "." + e).collect(Collectors.joining(", "));
  }
}
