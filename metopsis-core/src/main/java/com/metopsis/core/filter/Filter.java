package com.metopsis.core.filter;

import com.metopsis.core.internal.util.Lists;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A single filter, e.g. {@code scale=w=1280:h=-2}. Argument values are escaped automatically, so
 * expressions can be written naturally: {@code arg("w", "min(1280,iw)")}.
 *
 * @param name filter name, e.g. {@code scale}
 * @param instance optional instance name ({@code scale@main}), useful for runtime commands
 * @param args arguments in order; positional arguments have no key
 */
public record Filter(String name, Optional<String> instance, List<Filter.Arg> args) {

  private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9_]+");

  public Filter {
    requireIdentifier(name, "filter name");
    Objects.requireNonNull(instance, "instance");
    instance.ifPresent(i -> requireIdentifier(i, "instance name"));
    args = List.copyOf(args);
  }

  public static Filter of(String name) {
    return new Filter(name, Optional.empty(), List.of());
  }

  public Filter named(String instanceName) {
    return new Filter(name, Optional.of(instanceName), args);
  }

  /** A positional argument, e.g. the {@code 3} in {@code split=3}. */
  public Filter arg(String value) {
    return with(new Arg(null, value, true));
  }

  /** A named argument; the value is escaped. */
  public Filter arg(String key, String value) {
    return with(new Arg(key, value, true));
  }

  public Filter arg(String key, long value) {
    return arg(key, Long.toString(value));
  }

  /**
   * A named argument whose value the caller has already escaped at option level. Graph-level
   * escaping is still applied when the filter is embedded in a chain.
   */
  public Filter rawArg(String key, String value) {
    return with(new Arg(key, value, false));
  }

  private Filter with(Arg arg) {
    return new Filter(name, instance, Lists.append(args, arg));
  }

  /** The filter description with level-1 escaping applied (not yet escaped for a graph). */
  public String render() {
    StringBuilder sb = new StringBuilder(name);
    instance.ifPresent(i -> sb.append('@').append(i));
    if (!args.isEmpty()) {
      sb.append('=').append(args.stream().map(Arg::render).collect(Collectors.joining(":")));
    }
    return sb.toString();
  }

  private static void requireIdentifier(String value, String what) {
    Objects.requireNonNull(value, what);
    if (!IDENTIFIER.matcher(value).matches()) {
      throw new IllegalArgumentException("Invalid " + what + ": '" + value + "'");
    }
  }

  /**
   * A filter argument.
   *
   * @param key option name, or {@code null} for a positional argument
   * @param value the value
   * @param escape whether level-1 escaping is applied
   */
  public record Arg(String key, String value, boolean escape) {
    public Arg {
      Objects.requireNonNull(value, "value");
      if (key != null) {
        requireIdentifier(key, "argument name");
      }
    }

    String render() {
      String v = escape ? FilterEscaping.escapeValue(value) : value;
      return key == null ? v : key + "=" + v;
    }
  }
}
