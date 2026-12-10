package com.metopsis.core.internal.probe;

import com.metopsis.core.internal.json.Json;
import com.metopsis.core.internal.json.JsonObject;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.Chapter;
import com.metopsis.core.probe.Format;
import com.metopsis.core.probe.OtherStream;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.Rational;
import com.metopsis.core.probe.StreamHeader;
import com.metopsis.core.probe.StreamInfo;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Maps {@code ffprobe -print_format json -show_format -show_streams -show_chapters} output to the
 * public probe model.
 */
public final class ProbeResultMapper {

  /** Matroska stores stream durations as a tag: {@code 00:01:02.345000000}. */
  private static final Pattern SEXAGESIMAL = Pattern.compile("^(\\d+):(\\d{2}):(\\d{2}(?:\\.\\d+)?)$");

  private ProbeResultMapper() {}

  public static ProbeResult map(String json) {
    JsonObject root = Json.parseObject(json);
    JsonObject format =
        root.object("format").orElseThrow(() -> new IllegalArgumentException("No 'format' section"));
    return new ProbeResult(
        mapFormat(format),
        root.objects("streams").stream().map(ProbeResultMapper::mapStream).toList(),
        root.objects("chapters").stream().map(ProbeResultMapper::mapChapter).toList());
  }

  private static Format mapFormat(JsonObject f) {
    return new Format(
        f.string("filename").orElse(""),
        f.string("format_name").orElse("unknown"),
        f.string("format_long_name"),
        f.intValue("nb_streams").orElse(0),
        seconds(f, "start_time"),
        seconds(f, "duration"),
        f.longValue("size"),
        f.longValue("bit_rate"),
        tags(f));
  }

  private static StreamInfo mapStream(JsonObject s) {
    StreamHeader header = header(s);
    String type = s.string("codec_type").orElse("unknown");
    return switch (type) {
      case "video" -> video(header, s);
      case "audio" ->
          new AudioStream(
              header,
              s.intValue("sample_rate"),
              s.intValue("channels"),
              s.string("channel_layout"),
              s.string("sample_fmt"));
      case "subtitle" -> new SubtitleStream(header);
      default -> new OtherStream(header, type);
    };
  }

  private static VideoStream video(StreamHeader header, JsonObject s) {
    return new VideoStream(
        header,
        s.intValue("width").orElse(0),
        s.intValue("height").orElse(0),
        s.string("pix_fmt"),
        s.string("avg_frame_rate").flatMap(Rational::parse),
        s.string("r_frame_rate").flatMap(Rational::parse),
        s.string("sample_aspect_ratio").flatMap(Rational::parse),
        s.string("display_aspect_ratio").flatMap(Rational::parse),
        s.string("field_order"),
        s.string("color_space"),
        s.string("color_transfer"),
        s.string("color_primaries"),
        s.string("color_range"),
        s.intValue("bits_per_raw_sample"));
  }

  private static StreamHeader header(JsonObject s) {
    Map<String, String> tags = tags(s);
    Optional<Duration> duration =
        seconds(s, "duration")
            .or(
                () ->
                    tags.entrySet().stream()
                        .filter(e -> e.getKey().equalsIgnoreCase("DURATION"))
                        .findFirst()
                        .flatMap(e -> sexagesimal(e.getValue())));
    return new StreamHeader(
        s.intValue("index").orElse(-1),
        s.string("codec_name"),
        s.string("codec_long_name"),
        s.string("profile"),
        s.string("time_base").flatMap(Rational::parse),
        duration,
        s.longValue("bit_rate"),
        tags,
        new HashSet<>(s.object("disposition").map(JsonObject::truthyKeys).orElse(List.of())));
  }

  private static Chapter mapChapter(JsonObject c) {
    return new Chapter(
        c.longValue("id").orElse(0),
        seconds(c, "start_time").orElse(Duration.ZERO),
        seconds(c, "end_time").orElse(Duration.ZERO),
        c.object("tags").flatMap(t -> t.string("title")));
  }

  private static Map<String, String> tags(JsonObject o) {
    return o.object("tags").map(JsonObject::asStringMap).orElse(Map.of());
  }

  private static Optional<Duration> seconds(JsonObject o, String key) {
    return o.decimal(key).map(ProbeResultMapper::secondsToDuration);
  }

  private static Duration secondsToDuration(BigDecimal seconds) {
    return Duration.ofNanos(seconds.movePointRight(9).longValue());
  }

  static Optional<Duration> sexagesimal(String text) {
    Matcher m = SEXAGESIMAL.matcher(text.trim());
    if (!m.matches()) {
      return Optional.empty();
    }
    BigDecimal total =
        BigDecimal.valueOf(Long.parseLong(m.group(1)) * 3600 + Long.parseLong(m.group(2)) * 60)
            .add(new BigDecimal(m.group(3)));
    return Optional.of(secondsToDuration(total));
  }
}
