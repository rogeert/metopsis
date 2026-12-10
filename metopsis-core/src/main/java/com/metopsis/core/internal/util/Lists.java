package com.metopsis.core.internal.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Immutable list helpers. */
public final class Lists {

  private Lists() {}

  public static <T> List<T> append(List<T> list, T element) {
    Objects.requireNonNull(element, "element");
    List<T> copy = new ArrayList<>(list.size() + 1);
    copy.addAll(list);
    copy.add(element);
    return List.copyOf(copy);
  }
}
