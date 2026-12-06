package com.metopsis.core.filter;

import com.metopsis.core.internal.util.Lists;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** A complex filtergraph: chains separated by {@code ;}, passed via {@code -filter_complex}. */
public record FilterGraph(List<FilterChain> chains) {

  public FilterGraph {
    chains = List.copyOf(chains);
  }

  public static FilterGraph of(FilterChain... chains) {
    return new FilterGraph(Arrays.asList(chains));
  }

  public FilterGraph and(FilterChain chain) {
    return new FilterGraph(Lists.append(chains, chain));
  }

  public String render() {
    if (chains.isEmpty()) {
      throw new IllegalStateException("A filtergraph needs at least one chain");
    }
    return chains.stream().map(FilterChain::render).collect(Collectors.joining(";"));
  }
}
