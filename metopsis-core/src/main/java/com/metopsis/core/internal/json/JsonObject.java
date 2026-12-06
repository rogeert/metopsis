package com.metopsis.core.internal.json;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * A typed, lenient view over a parsed JSON object. FFprobe emits many numbers as strings
 * ({@code "duration": "12.000000"}) and uses {@code "N/A"} for unknown values; the numeric getters
 * accept both representations and treat {@code "N/A"} as absent.
 */
public final class JsonObject {

  private final Map<?, ?> members;

  JsonObject(Map<?, ?> members) {
    this.members = members;
  }

  public boolean has(String key) {
    return members.get(key) != null;
  }

  public Optional<String> string(String key) {
    Object v = members.get(key);
    if (v == null) {
      return Optional.empty();
    }
    String s = v instanceof BigDecimal d ? d.toPlainString() : v.toString();
    return s.isEmpty() || s.equals("N/A") ? Optional.empty() : Optional.of(s);
  }

  public Optional<BigDecimal> decimal(String key) {
    Object v = members.get(key);
    if (v instanceof BigDecimal d) {
      return Optional.of(d);
    }
    return string(key)
        .flatMap(
            s -> {
              try {
                return Optional.of(new BigDecimal(s.trim()));
              } catch (NumberFormatException e) {
                return Optional.empty();
              }
            });
  }

  public OptionalLong longValue(String key) {
    return decimal(key)
        .map(
            d -> {
              try {
                return OptionalLong.of(d.longValueExact());
              } catch (ArithmeticException e) {
                return OptionalLong.of(d.longValue());
              }
            })
        .orElse(OptionalLong.empty());
  }

  public OptionalInt intValue(String key) {
    OptionalLong l = longValue(key);
    return l.isPresent() ? OptionalInt.of(Math.toIntExact(l.getAsLong())) : OptionalInt.empty();
  }

  public OptionalDouble doubleValue(String key) {
    return decimal(key).map(d -> OptionalDouble.of(d.doubleValue())).orElse(OptionalDouble.empty());
  }

  public Optional<JsonObject> object(String key) {
    return members.get(key) instanceof Map<?, ?> m ? Optional.of(new JsonObject(m)) : Optional.empty();
  }

  public List<JsonObject> objects(String key) {
    if (!(members.get(key) instanceof List<?> list)) {
      return List.of();
    }
    return list.stream()
        .filter(Map.class::isInstance)
        .map(m -> new JsonObject((Map<?, ?>) m))
        .toList();
  }

  /** All members rendered as strings (nested values excluded); for tags. */
  public Map<String, String> asStringMap() {
    Map<String, String> out = new LinkedHashMap<>();
    members.forEach(
        (k, v) -> {
          if (v instanceof String || v instanceof BigDecimal || v instanceof Boolean) {
            out.put(k.toString(), v instanceof BigDecimal d ? d.toPlainString() : v.toString());
          }
        });
    return out;
  }

  /** Keys whose value is numerically or literally true; for FFprobe dispositions (0/1). */
  public List<String> truthyKeys() {
    return members.entrySet().stream()
        .filter(
            e ->
                Boolean.TRUE.equals(e.getValue())
                    || (e.getValue() instanceof BigDecimal d && d.signum() != 0))
        .map(e -> e.getKey().toString())
        .toList();
  }
}
