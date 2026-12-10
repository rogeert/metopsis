package com.metopsis.core.command;

import com.metopsis.core.filter.FilterChain;
import java.util.Objects;

/** What an {@code -map} option selects: an input stream or a labelled filtergraph output. */
public sealed interface MapTarget {

  /** The argument passed after {@code -map}. */
  String toArgument();

  static MapTarget stream(StreamSpecifier specifier) {
    return new Stream(specifier);
  }

  static MapTarget label(String label) {
    return new Label(label);
  }

  record Stream(StreamSpecifier specifier) implements MapTarget {
    public Stream {
      Objects.requireNonNull(specifier, "specifier");
      specifier.toMapArgument(); // fail fast if no input index
    }

    @Override
    public String toArgument() {
      return specifier.toMapArgument();
    }
  }

  record Label(String label) implements MapTarget {
    public Label {
      FilterChain.requireValidLabel(label);
    }

    @Override
    public String toArgument() {
      return "[" + label + "]";
    }
  }
}
