package com.metopsis.core.hls;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Reads multivariant ("master") playlists back into the model, so a package can be extended
 * (another audio language, a subtitle track) without being re-encoded.
 *
 * <p>Strict on purpose: a playlist is read only if everything in it fits the model, because it is
 * read in order to be rewritten. A tag or attribute the model cannot carry ({@code
 * EXT-X-I-FRAME-STREAM-INF}, {@code CLOSED-CAPTIONS}, {@code CHANNELS="16/JOC"}, ...) is refused
 * with its line number instead of being dropped on the next write. Comments are not kept.
 */
public final class PlaylistParser {

  private static final Set<String> MEDIA_ATTRIBUTES =
      Set.of("TYPE", "GROUP-ID", "NAME", "LANGUAGE", "DEFAULT", "AUTOSELECT", "FORCED", "CHANNELS", "URI");
  private static final Set<String> VARIANT_ATTRIBUTES =
      Set.of("BANDWIDTH", "AVERAGE-BANDWIDTH", "CODECS", "RESOLUTION", "FRAME-RATE", "AUDIO", "SUBTITLES");

  private PlaylistParser() {}

  /** @throws PlaylistParseException if the text is not a master playlist this model can carry */
  public static MasterPlaylist parseMaster(String text) {
    String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
    int first = 0;
    while (first < lines.length && lines[first].isBlank()) {
      first++;
    }
    if (first == lines.length || !lines[first].strip().equals("#EXTM3U")) {
      throw new PlaylistParseException(first + 1, "not a playlist: the first line must be #EXTM3U");
    }
    int version = 1;
    boolean independent = false;
    List<Rendition> renditions = new ArrayList<>();
    List<VariantStream> variants = new ArrayList<>();
    Map<String, String> pendingVariant = null;
    int pendingLine = 0;
    for (int i = first + 1; i < lines.length; i++) {
      int lineNumber = i + 1;
      String line = lines[i].strip();
      if (line.isEmpty()) {
        continue;
      }
      if (pendingVariant != null) {
        if (line.startsWith("#")) {
          throw new PlaylistParseException(lineNumber, "expected the URI of the variant on line " + pendingLine);
        }
        variants.add(variant(pendingVariant, line, pendingLine));
        pendingVariant = null;
        continue;
      }
      if (!line.startsWith("#EXT")) {
        if (line.startsWith("#")) {
          continue; // a comment
        }
        throw new PlaylistParseException(lineNumber, "a URI without #EXT-X-STREAM-INF before it");
      }
      int colon = line.indexOf(':');
      String tag = colon < 0 ? line : line.substring(0, colon);
      String value = colon < 0 ? "" : line.substring(colon + 1);
      switch (tag) {
        case "#EXT-X-VERSION" -> version = integer(value, lineNumber, "EXT-X-VERSION");
        case "#EXT-X-INDEPENDENT-SEGMENTS" -> independent = true;
        case "#EXT-X-MEDIA" -> renditions.add(rendition(attributes(value, lineNumber, MEDIA_ATTRIBUTES), lineNumber));
        case "#EXT-X-STREAM-INF" -> {
          pendingVariant = attributes(value, lineNumber, VARIANT_ATTRIBUTES);
          pendingLine = lineNumber;
        }
        case "#EXTINF", "#EXT-X-TARGETDURATION", "#EXT-X-MEDIA-SEQUENCE" ->
            throw new PlaylistParseException(lineNumber, "this is a media playlist, not a master playlist");
        default -> throw new PlaylistParseException(lineNumber, tag + " is not supported, so this playlist cannot be rewritten");
      }
    }
    if (pendingVariant != null) {
      throw new PlaylistParseException(pendingLine, "the variant has no URI");
    }
    try {
      return new MasterPlaylist(version, independent, renditions, variants);
    } catch (IllegalArgumentException e) {
      throw new PlaylistParseException(0, e.getMessage());
    }
  }

  /**
   * The duration of a media playlist: the sum of its {@code EXTINF} durations.
   *
   * @throws PlaylistParseException if it is not a media playlist or has no segment
   */
  public static Duration mediaDuration(String text) {
    String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
    if (lines.length == 0 || !lines[0].strip().equals("#EXTM3U")) {
      throw new PlaylistParseException(1, "not a playlist: the first line must be #EXTM3U");
    }
    BigDecimal total = BigDecimal.ZERO;
    int segments = 0;
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i].strip();
      if (line.startsWith("#EXTINF:")) {
        String value = line.substring("#EXTINF:".length());
        int comma = value.indexOf(',');
        try {
          total = total.add(new BigDecimal(comma < 0 ? value : value.substring(0, comma)));
        } catch (NumberFormatException e) {
          throw new PlaylistParseException(i + 1, "EXTINF duration is not a number");
        }
        segments++;
      }
    }
    if (segments == 0) {
      throw new PlaylistParseException(0, "the playlist has no segment");
    }
    return Duration.ofNanos(total.movePointRight(9).longValue());
  }

  private static Rendition rendition(Map<String, String> a, int line) {
    String type = required(a, "TYPE", line);
    Rendition.Type kind =
        switch (type) {
          case "AUDIO" -> Rendition.Type.AUDIO;
          case "SUBTITLES" -> Rendition.Type.SUBTITLES;
          default -> throw new PlaylistParseException(line, "EXT-X-MEDIA TYPE=" + type + " is not supported");
        };
    boolean isDefault = yesNo(a, "DEFAULT", false, line);
    OptionalInt channels = OptionalInt.empty();
    if (a.containsKey("CHANNELS")) {
      if (kind != Rendition.Type.AUDIO) {
        throw new PlaylistParseException(line, "CHANNELS on a subtitle rendition");
      }
      channels = OptionalInt.of(integer(a.get("CHANNELS"), line, "CHANNELS"));
    }
    if (a.containsKey("FORCED") && kind != Rendition.Type.SUBTITLES) {
      throw new PlaylistParseException(line, "FORCED on an audio rendition");
    }
    try {
      return new Rendition(
          kind,
          required(a, "GROUP-ID", line),
          required(a, "NAME", line),
          Optional.ofNullable(a.get("LANGUAGE")),
          isDefault,
          // DEFAULT=YES implies AUTOSELECT=YES (RFC 8216 4.3.4.1); absent, it follows DEFAULT
          yesNo(a, "AUTOSELECT", isDefault, line),
          yesNo(a, "FORCED", false, line),
          channels,
          // without a URI the audio is muxed into the variants: nothing this model can extend
          required(a, "URI", line));
    } catch (IllegalArgumentException e) {
      throw new PlaylistParseException(line, e.getMessage());
    }
  }

  private static VariantStream variant(Map<String, String> a, String uri, int line) {
    Optional<VariantStream.Resolution> resolution = Optional.empty();
    if (a.containsKey("RESOLUTION")) {
      String[] wh = a.get("RESOLUTION").split("x", -1);
      if (wh.length != 2) {
        throw new PlaylistParseException(line, "RESOLUTION must be <width>x<height>");
      }
      resolution =
          Optional.of(new VariantStream.Resolution(integer(wh[0], line, "RESOLUTION"), integer(wh[1], line, "RESOLUTION")));
    }
    OptionalDouble frameRate = OptionalDouble.empty();
    if (a.containsKey("FRAME-RATE")) {
      try {
        frameRate = OptionalDouble.of(Double.parseDouble(a.get("FRAME-RATE")));
      } catch (NumberFormatException e) {
        throw new PlaylistParseException(line, "FRAME-RATE is not a number");
      }
    }
    List<String> codecs =
        a.containsKey("CODECS") ? List.of(a.get("CODECS").split("\\s*,\\s*", -1)) : List.of();
    try {
      return new VariantStream(
          uri,
          longValue(required(a, "BANDWIDTH", line), line, "BANDWIDTH"),
          a.containsKey("AVERAGE-BANDWIDTH")
              ? OptionalLong.of(longValue(a.get("AVERAGE-BANDWIDTH"), line, "AVERAGE-BANDWIDTH"))
              : OptionalLong.empty(),
          codecs,
          resolution,
          frameRate,
          Optional.ofNullable(a.get("AUDIO")),
          Optional.ofNullable(a.get("SUBTITLES")));
    } catch (IllegalArgumentException e) {
      throw new PlaylistParseException(line, e.getMessage());
    }
  }

  /** An attribute list (RFC 8216 4.2): {@code NAME=value} pairs, quoted strings may hold commas. */
  static Map<String, String> attributes(String text, int line, Set<String> allowed) {
    Map<String, String> out = new LinkedHashMap<>();
    int i = 0;
    while (i < text.length()) {
      int eq = text.indexOf('=', i);
      if (eq < 0) {
        throw new PlaylistParseException(line, "malformed attribute list");
      }
      String name = text.substring(i, eq).strip();
      String value;
      int next;
      if (eq + 1 < text.length() && text.charAt(eq + 1) == '"') {
        int close = text.indexOf('"', eq + 2);
        if (close < 0) {
          throw new PlaylistParseException(line, "unterminated quoted string for " + name);
        }
        value = text.substring(eq + 2, close);
        next = close + 1;
      } else {
        int comma = text.indexOf(',', eq + 1);
        next = comma < 0 ? text.length() : comma;
        value = text.substring(eq + 1, next).strip();
      }
      if (!allowed.contains(name)) {
        throw new PlaylistParseException(line, "attribute " + name + " is not supported, so this playlist cannot be rewritten");
      }
      if (out.put(name, value) != null) {
        throw new PlaylistParseException(line, "attribute " + name + " appears twice");
      }
      if (next < text.length() && text.charAt(next) != ',') {
        throw new PlaylistParseException(line, "expected ',' after " + name);
      }
      i = next + 1;
    }
    return out;
  }

  private static String required(Map<String, String> a, String name, int line) {
    String v = a.get(name);
    if (v == null) {
      throw new PlaylistParseException(line, name + " is missing");
    }
    return v;
  }

  private static boolean yesNo(Map<String, String> a, String name, boolean absent, int line) {
    String v = a.get(name);
    if (v == null) {
      return absent;
    }
    return switch (v) {
      case "YES" -> true;
      case "NO" -> false;
      default -> throw new PlaylistParseException(line, name + " must be YES or NO");
    };
  }

  private static int integer(String text, int line, String what) {
    try {
      return Integer.parseInt(text.strip());
    } catch (NumberFormatException e) {
      throw new PlaylistParseException(line, what + " must be a whole number, found '" + text + "'");
    }
  }

  private static long longValue(String text, int line, String what) {
    try {
      return Long.parseLong(text.strip());
    } catch (NumberFormatException e) {
      throw new PlaylistParseException(line, what + " must be a whole number, found '" + text + "'");
    }
  }
}
