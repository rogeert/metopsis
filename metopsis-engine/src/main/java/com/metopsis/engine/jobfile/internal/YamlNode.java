package com.metopsis.engine.jobfile.internal;

import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * A path-aware, strict view of a YAML mapping. Every accessor reports type errors to {@link
 * Problems} with the exact path and returns empty, so parsing continues and reports all problems.
 */
public final class YamlNode {

  private final String path;
  private final Map<String, Object> map;
  private final Problems problems;

  private YamlNode(String path, Map<String, Object> map, Problems problems) {
    this.path = path;
    this.map = map;
    this.problems = problems;
  }

  /** {@code value} as a mapping, or empty (with a problem) if it is something else. */
  public static Optional<YamlNode> of(Object value, String path, Problems problems) {
    if (value instanceof Map<?, ?> m) {
      Map<String, Object> copy = new LinkedHashMap<>();
      m.forEach((k, v) -> copy.put(String.valueOf(k), v));
      return Optional.of(new YamlNode(path, copy, problems));
    }
    problems.add(path, "expected a mapping (key: value), found " + describe(value));
    return Optional.empty();
  }

  public String path() {
    return path;
  }

  public String path(String key) {
    return Paths.child(path, key);
  }

  public Problems problems() {
    return problems;
  }

  /** Reports keys outside {@code allowed}, suggesting the closest allowed one. */
  public YamlNode allowOnly(String... allowed) {
    Set<String> keys = new TreeSet<>(Arrays.asList(allowed));
    for (String key : map.keySet()) {
      if (!keys.contains(key)) {
        String hint = Suggest.closest(key, keys).map(s -> "; did you mean '" + s + "'?").orElse("; allowed: " + keys);
        problems.add(path(key), "unknown key" + hint);
      }
    }
    return this;
  }

  public boolean has(String key) {
    return map.get(key) != null;
  }

  public Optional<Object> raw(String key) {
    return Optional.ofNullable(map.get(key));
  }

  public Optional<String> string(String key) {
    Object v = map.get(key);
    if (v == null) {
      return Optional.empty();
    }
    if (v instanceof String s) {
      return Optional.of(s);
    }
    if (v instanceof Number n) {
      return Optional.of(n.toString());
    }
    problems.add(path(key), "expected text, found " + describe(v));
    return Optional.empty();
  }

  public Optional<String> requiredString(String key) {
    if (!has(key)) {
      problems.add(path(key), "is required");
      return Optional.empty();
    }
    return string(key);
  }

  public Optional<Integer> integer(String key, int min, int max) {
    Object v = map.get(key);
    if (v == null) {
      return Optional.empty();
    }
    if (v instanceof Integer || v instanceof Long || v instanceof BigInteger) {
      long n = ((Number) v).longValue();
      if (n < min || n > max) {
        problems.add(path(key), "must be between " + min + " and " + max + ", found " + n);
        return Optional.empty();
      }
      return Optional.of((int) n);
    }
    problems.add(path(key), "expected a whole number, found " + describe(v));
    return Optional.empty();
  }

  public Optional<Boolean> bool(String key) {
    Object v = map.get(key);
    if (v == null) {
      return Optional.empty();
    }
    if (v instanceof Boolean b) {
      return Optional.of(b);
    }
    problems.add(path(key), "expected true or false, found " + describe(v));
    return Optional.empty();
  }

  public Optional<Duration> duration(String key) {
    Object v = map.get(key);
    if (v == null) {
      return Optional.empty();
    }
    Optional<Duration> d = Durations.parse(v);
    if (d.isEmpty()) {
      problems.add(path(key), "expected a duration such as 30s, 10m, 1h30m or PT6S, found " + describe(v));
    }
    return d;
  }

  public Optional<YamlNode> object(String key) {
    Object v = map.get(key);
    return v == null ? Optional.empty() : of(v, path(key), problems);
  }

  /** A list; a single scalar is accepted as a one-element list. */
  public List<Object> list(String key) {
    Object v = map.get(key);
    if (v == null) {
      return List.of();
    }
    if (v instanceof List<?> l) {
      return new ArrayList<>(l);
    }
    if (v instanceof Map<?, ?>) {
      problems.add(path(key), "expected a list, found a mapping");
      return List.of();
    }
    return List.of(v);
  }

  public List<String> stringList(String key) {
    List<String> out = new ArrayList<>();
    List<Object> items = list(key);
    for (int i = 0; i < items.size(); i++) {
      Object item = items.get(i);
      if (item instanceof String || item instanceof Number) {
        out.add(item.toString());
      } else {
        problems.add(Paths.index(path(key), i), "expected text, found " + describe(item));
      }
    }
    return out;
  }

  /**
   * A list of track positions ({@code tracks: [1, 3]}): whole numbers from 1, each once.
   */
  public List<Integer> positions(String key) {
    List<Integer> out = new ArrayList<>();
    List<Object> items = list(key);
    for (int i = 0; i < items.size(); i++) {
      Object item = items.get(i);
      if (!(item instanceof Integer || item instanceof Long || item instanceof BigInteger)) {
        problems.add(Paths.index(path(key), i), "expected a track number (1 is the first), found " + describe(item));
      } else if (((Number) item).longValue() < 1 || ((Number) item).longValue() > 999) {
        problems.add(Paths.index(path(key), i), "track numbers start at 1, found " + item);
      } else if (out.contains(((Number) item).intValue())) {
        problems.add(Paths.index(path(key), i), "track " + item + " is listed twice");
      } else {
        out.add(((Number) item).intValue());
      }
    }
    return out;
  }

  public Map<String, String> stringMap(String key) {
    Map<String, String> out = new LinkedHashMap<>();
    object(key).ifPresent(o -> o.map.forEach((k, v) -> {
      if (v instanceof String || v instanceof Number || v instanceof Boolean) {
        out.put(k, v.toString());
      } else {
        problems.add(o.path(k), "expected text, found " + describe(v));
      }
    }));
    return out;
  }

  /**
   * An enum constant, case-insensitive, with {@code -} and {@code _} interchangeable. {@code
   * aliases} map extra spellings to constants.
   */
  public <E extends Enum<E>> Optional<E> enumValue(String key, Class<E> type, Map<String, E> aliases) {
    return string(key).flatMap(s -> {
      String normalized = s.trim().toUpperCase(Locale.ROOT).replace('-', '_');
      Optional<E> alias = Optional.ofNullable(aliases.get(s.trim().toLowerCase(Locale.ROOT)));
      if (alias.isPresent()) {
        return alias;
      }
      for (E constant : type.getEnumConstants()) {
        if (constant.name().equals(normalized)) {
          return Optional.of(constant);
        }
      }
      List<String> names = new ArrayList<>(aliases.keySet());
      for (E constant : type.getEnumConstants()) {
        names.add(constant.name().toLowerCase(Locale.ROOT).replace('_', '-'));
      }
      problems.add(path(key), "unknown value '" + s + "'; expected one of " + new TreeSet<>(names));
      return Optional.empty();
    });
  }

  static String describe(Object value) {
    if (value == null) {
      return "nothing";
    }
    if (value instanceof Map<?, ?>) {
      return "a mapping";
    }
    if (value instanceof List<?>) {
      return "a list";
    }
    if (value instanceof String s) {
      return "'" + s + "'";
    }
    return value.toString();
  }
}
