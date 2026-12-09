package com.metopsis.core.hls;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
 * An attribute list (RFC 8216 4.2): {@code NAME=value} pairs, where a quoted string may hold commas.
 * Parsed with the line it came from, so every typed getter reports a bad value with its line.
 */
final class AttributeList {

  private final Map<String, String> values;
  private final int line;

  private AttributeList(Map<String, String> values, int line) {
    this.values = values;
    this.line = line;
  }

  /**
   * @param allowed the attributes the model can carry; any other is refused, since the playlist is
   *     read in order to be rewritten and would lose it
   */
  static AttributeList parse(String text, int line, Set<String> allowed) {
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
    return new AttributeList(out, line);
  }

  int line() {
    return line;
  }

  boolean has(String name) {
    return values.containsKey(name);
  }

  Optional<String> optional(String name) {
    return Optional.ofNullable(values.get(name));
  }

  String required(String name) {
    return optional(name).orElseThrow(() -> new PlaylistParseException(line, name + " is missing"));
  }

  /** {@code YES} or {@code NO}; {@code absent} when the attribute is not there. */
  boolean yesNo(String name, boolean absent) {
    return optional(name)
        .map(v -> switch (v) {
          case "YES" -> true;
          case "NO" -> false;
          default -> throw new PlaylistParseException(line, name + " must be YES or NO");
        })
        .orElse(absent);
  }

  OptionalInt integer(String name) {
    return has(name) ? OptionalInt.of(integer(values.get(name), name)) : OptionalInt.empty();
  }

  long requiredLong(String name) {
    return wholeNumber(required(name), name);
  }

  OptionalLong optionalLong(String name) {
    return has(name) ? OptionalLong.of(wholeNumber(values.get(name), name)) : OptionalLong.empty();
  }

  OptionalDouble decimal(String name) {
    if (!has(name)) {
      return OptionalDouble.empty();
    }
    try {
      return OptionalDouble.of(Double.parseDouble(values.get(name)));
    } catch (NumberFormatException e) {
      throw new PlaylistParseException(line, name + " is not a number");
    }
  }

  /** A comma-separated list inside a quoted string, e.g. {@code CODECS}. */
  List<String> list(String name) {
    return optional(name).map(v -> List.of(v.split("\\s*,\\s*", -1))).orElse(List.of());
  }

  Optional<VariantStream.Resolution> resolution(String name) {
    return optional(name).map(v -> {
      String[] wh = v.split("x", -1);
      if (wh.length != 2) {
        throw new PlaylistParseException(line, name + " must be <width>x<height>");
      }
      return new VariantStream.Resolution(integer(wh[0], name), integer(wh[1], name));
    });
  }

  private int integer(String text, String name) {
    try {
      return Integer.parseInt(text.strip());
    } catch (NumberFormatException e) {
      throw new PlaylistParseException(line, name + " must be a whole number, found '" + text + "'");
    }
  }

  private long wholeNumber(String text, String name) {
    try {
      return Long.parseLong(text.strip());
    } catch (NumberFormatException e) {
      throw new PlaylistParseException(line, name + " must be a whole number, found '" + text + "'");
    }
  }

  /** Renders an attribute list, in the order the attributes are added. */
  static final class Builder {

    private final List<String> attributes = new ArrayList<>();

    /** A quoted string; it cannot contain a double quote or a line break. */
    Builder quoted(String name, String value) {
      if (value.indexOf('"') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
        throw new IllegalArgumentException("Quoted-string attributes cannot contain '\"' or line breaks: " + value);
      }
      return plain(name, '"' + value + '"');
    }

    Builder quoted(String name, Optional<String> value) {
      value.ifPresent(v -> quoted(name, v));
      return this;
    }

    /** An enumerated string, a number or a resolution: written as is. */
    Builder plain(String name, Object value) {
      attributes.add(name + "=" + value);
      return this;
    }

    Builder yesNo(String name, boolean value) {
      return plain(name, value ? "YES" : "NO");
    }

    Builder decimal(String name, double value, int scale) {
      return plain(name, decimal(value, scale));
    }

    static String decimal(double value, int scale) {
      return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    @Override
    public String toString() {
      return String.join(",", attributes);
    }
  }
}
