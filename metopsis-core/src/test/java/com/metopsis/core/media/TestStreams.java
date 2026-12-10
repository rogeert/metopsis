package com.metopsis.core.media;

import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.Format;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.Rational;
import com.metopsis.core.probe.StreamHeader;
import com.metopsis.core.probe.StreamInfo;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;

/** Builders for synthetic probe results. */
public final class TestStreams {

  private TestStreams() {}

  public static StreamHeader header(int index, String codec, String language, Set<String> dispositions) {
    Map<String, String> tags = new HashMap<>();
    if (language != null) {
      tags.put("language", language);
    }
    return new StreamHeader(index, Optional.of(codec), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty(), OptionalLong.empty(), tags, dispositions);
  }

  public static VideoStream video(int width, int height, String fps) {
    return video(width, height, fps, null, null, "progressive");
  }

  public static VideoStream video(int width, int height, String fps, String sar, String transfer, String fieldOrder) {
    return new VideoStream(
        header(0, "h264", null, Set.of("default")),
        width,
        height,
        Optional.of("yuv420p"),
        Rational.parse(fps),
        Rational.parse(fps),
        Optional.ofNullable(sar).flatMap(Rational::parse),
        Optional.empty(),
        Optional.ofNullable(fieldOrder),
        Optional.empty(),
        Optional.ofNullable(transfer),
        Optional.empty(),
        Optional.empty(),
        OptionalInt.empty());
  }

  public static AudioStream audio(int index, String language, boolean isDefault) {
    return new AudioStream(
        header(index, "eac3", language, isDefault ? Set.of("default") : Set.of()),
        OptionalInt.of(48000), OptionalInt.of(6), Optional.of("5.1(side)"), Optional.of("fltp"));
  }

  public static SubtitleStream subtitle(int index, String codec, String language, boolean forced) {
    return new SubtitleStream(header(index, codec, language, forced ? Set.of("forced") : Set.of()));
  }

  public static ProbeResult probe(Duration duration, StreamInfo... streams) {
    return new ProbeResult(
        new Format("/media/in/movie.mkv", "matroska,webm", Optional.empty(), streams.length,
            Optional.of(Duration.ZERO), Optional.ofNullable(duration), OptionalLong.empty(), OptionalLong.empty(), Map.of()),
        List.of(streams),
        List.of());
  }
}
