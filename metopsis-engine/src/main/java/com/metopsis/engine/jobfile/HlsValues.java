package com.metopsis.engine.jobfile;

import com.metopsis.engine.jobfile.internal.Paths;
import com.metopsis.engine.jobfile.internal.YamlNode;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.hardware.Cpu;
import com.metopsis.core.media.hardware.HardwareProfile;
import com.metopsis.core.media.hardware.Nvenc;
import com.metopsis.core.media.hardware.Qsv;
import com.metopsis.core.media.hardware.Vaapi;
import com.metopsis.core.media.hardware.VideoToolbox;
import com.metopsis.core.media.ladder.Ladder;
import com.metopsis.core.media.ladder.Rung;
import com.metopsis.core.media.packaging.AudioSettings;
import com.metopsis.core.media.packaging.SegmentFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Values the HLS task types share: segments, audio settings, the ladder and the hardware. */
final class HlsValues {

  private static final Map<String, Rung> NAMED_RUNGS = new LinkedHashMap<>();

  static {
    Ladder.uhd().rungs().forEach(r -> NAMED_RUNGS.put(r.name(), r));
  }

  private HlsValues() {}

  /** {@code segmentDuration}: 6 s unless set; see {@link #checkSegmentDuration}. */
  static Duration segmentDuration(YamlNode t) {
    return t.duration("segmentDuration").orElse(Duration.ofSeconds(6));
  }

  static void checkSegmentDuration(YamlNode t, Duration segment) {
    if (segment.compareTo(Duration.ofSeconds(1)) < 0) {
      t.problems().add(t.path("segmentDuration"), "must be at least 1s");
    }
  }

  /** {@code segmentFormat}: fmp4 (alias cmaf) unless set, or ts. */
  static SegmentFormat segmentFormat(YamlNode t) {
    return t.enumValue("segmentFormat", SegmentFormat.class, Map.of("ts", SegmentFormat.MPEG_TS, "cmaf", SegmentFormat.FMP4))
        .orElse(SegmentFormat.FMP4);
  }

  static AudioSettings audioSettings(YamlNode o, Set<String> languages) {
    AudioSettings defaults = AudioSettings.defaults();
    return new AudioSettings(
        o.integer("bitrate", 16, 1024).orElse(defaults.bitrateKbps()),
        o.integer("channels", 1, 8).orElse(defaults.channels()),
        o.integer("sampleRate", 8_000, 192_000).orElse(defaults.sampleRate()),
        languages);
  }

  /** {@code ladder}: {@code standard}, {@code uhd}, or a list of rung names and {@code {name, width, height, bitrate}}. */
  static Optional<Ladder> ladder(YamlNode t) {
    Optional<Object> raw = t.raw("ladder");
    if (raw.isEmpty()) {
      return Optional.empty();
    }
    if (raw.get() instanceof String name) {
      return switch (name.toLowerCase(Locale.ROOT)) {
        case "standard" -> Optional.of(Ladder.standard());
        case "uhd" -> Optional.of(Ladder.uhd());
        default -> {
          t.problems().add(t.path("ladder"), "unknown ladder '" + name + "'; use standard, uhd or a list of rungs");
          yield Optional.empty();
        }
      };
    }
    List<Object> items = t.list("ladder");
    List<Rung> rungs = new ArrayList<>();
    for (int i = 0; i < items.size(); i++) {
      String path = Paths.index(t.path("ladder"), i);
      Object item = items.get(i);
      if (item instanceof String name) {
        Rung rung = NAMED_RUNGS.get(name.toLowerCase(Locale.ROOT));
        if (rung == null) {
          t.problems().add(path, "unknown rung '" + name + "'; known: " + NAMED_RUNGS.keySet() + ", or {name, width, height, bitrate}");
        } else {
          rungs.add(rung);
        }
      } else {
        YamlNode.of(item, path, t.problems()).flatMap(HlsValues::rung).ifPresent(rungs::add);
      }
    }
    if (rungs.isEmpty()) {
      if (items.isEmpty()) {
        t.problems().add(t.path("ladder"), "needs at least one rung");
      }
      return Optional.empty();
    }
    return Optional.of(new Ladder(rungs));
  }

  private static Optional<Rung> rung(YamlNode o) {
    o.allowOnly("name", "width", "height", "bitrate");
    Optional<String> name = o.requiredString("name");
    Optional<Integer> w = o.integer("width", 2, 16384);
    Optional<Integer> h = o.integer("height", 2, 16384);
    Optional<Integer> br = o.integer("bitrate", 50, 200_000);
    if (!o.has("width")) {
      o.problems().add(o.path("width"), "is required");
    }
    if (!o.has("height")) {
      o.problems().add(o.path("height"), "is required");
    }
    if (!o.has("bitrate")) {
      o.problems().add(o.path("bitrate"), "is required (H.264 kbps at full size)");
    }
    if (name.isPresent() && w.isPresent() && h.isPresent() && br.isPresent()) {
      return Optional.of(new Rung(name.get(), w.get(), h.get(), br.get()));
    }
    return Optional.empty();
  }

  /** {@code hardware}: a profile name, or a mapping with its {@code type} and settings. */
  static Optional<HardwareProfile> hardware(YamlNode t) {
    Optional<Object> raw = t.raw("hardware");
    if (raw.isEmpty()) {
      return Optional.empty();
    }
    Map<String, Object> spec = new LinkedHashMap<>();
    if (raw.get() instanceof String type) {
      spec.put("type", type);
    } else if (raw.get() instanceof Map<?, ?> m) {
      m.forEach((k, v) -> spec.put(String.valueOf(k), v));
    } else {
      t.problems().add(t.path("hardware"), "expected cpu, nvenc, vaapi, qsv, videotoolbox or a mapping with 'type'");
      return Optional.empty();
    }
    YamlNode h = YamlNode.of(spec, t.path("hardware"), t.problems()).orElseThrow();
    EncoderSpeed speed = h.enumValue("speed", EncoderSpeed.class, Map.of()).orElse(EncoderSpeed.BALANCED);
    Optional<String> type = h.requiredString("type");
    if (type.isEmpty()) {
      return Optional.empty();
    }
    return switch (type.get().toLowerCase(Locale.ROOT)) {
      case "cpu" -> {
        h.allowOnly("type", "speed");
        yield Optional.of(new Cpu(speed));
      }
      case "nvenc", "cuda" -> {
        h.allowOnly("type", "speed", "device", "zeroCopy");
        yield Optional.of(new Nvenc(h.integer("device", 0, 63).orElse(0), speed, h.bool("zeroCopy").orElse(true)));
      }
      case "vaapi" -> {
        h.allowOnly("type", "speed", "device");
        yield Optional.of(new Vaapi(h.string("device").orElse(Vaapi.DEFAULT_DEVICE), speed));
      }
      case "qsv" -> {
        h.allowOnly("type", "speed");
        yield Optional.of(new Qsv(speed));
      }
      case "videotoolbox" -> {
        h.allowOnly("type", "speed");
        yield Optional.of(new VideoToolbox(speed));
      }
      default -> {
        h.problems().add(h.path("type"), "unknown hardware '" + type.get() + "'; expected cpu, nvenc, vaapi, qsv or videotoolbox");
        yield Optional.empty();
      }
    };
  }
}
