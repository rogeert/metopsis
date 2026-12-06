package com.metopsis.core.filter;

import com.metopsis.core.internal.util.Lists;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A linear chain of filters with optional input and output pads: {@code [0:v]scale=...,fps=30[v1]}.
 *
 * <pre>{@code
 * FilterChain.from("0:v")
 *     .then(Filters.scale(1280, -2))
 *     .then(Filters.fps("30"))
 *     .to("v720");
 * }</pre>
 */
public record FilterChain(List<String> inputs, List<Filter> filters, List<String> outputs) {

  /** Stream specifiers ({@code 0:v:0}) and plain identifiers are valid labels. */
  private static final Pattern LABEL = Pattern.compile("[A-Za-z0-9_.:\\-]+");

  public FilterChain {
    inputs = List.copyOf(inputs);
    filters = List.copyOf(filters);
    outputs = List.copyOf(outputs);
    inputs.forEach(FilterChain::requireValidLabel);
    outputs.forEach(FilterChain::requireValidLabel);
  }

  /** A chain without input pads, starting with {@code filter}. */
  public static FilterChain of(Filter filter) {
    return new FilterChain(List.of(), List.of(filter), List.of());
  }

  /** A chain reading from the given pads; add filters with {@link #then(Filter)}. */
  public static FilterChain from(String... inputLabels) {
    return new FilterChain(Arrays.asList(inputLabels), List.of(), List.of());
  }

  public FilterChain then(Filter filter) {
    return new FilterChain(inputs, Lists.append(filters, filter), outputs);
  }

  public FilterChain to(String... outputLabels) {
    return new FilterChain(inputs, filters, Arrays.asList(outputLabels));
  }

  /** Renders the chain with graph-level escaping. */
  public String render() {
    if (filters.isEmpty()) {
      throw new IllegalStateException("A filter chain needs at least one filter");
    }
    return pads(inputs)
        + filters.stream()
            .map(f -> FilterEscaping.escapeForGraph(f.render()))
            .collect(Collectors.joining(","))
        + pads(outputs);
  }

  private static String pads(List<String> labels) {
    return labels.stream().map(l -> "[" + l + "]").collect(Collectors.joining());
  }

  public static String requireValidLabel(String label) {
    Objects.requireNonNull(label, "label");
    if (!LABEL.matcher(label).matches()) {
      throw new IllegalArgumentException("Invalid filter pad label: '" + label + "'");
    }
    return label;
  }
}
