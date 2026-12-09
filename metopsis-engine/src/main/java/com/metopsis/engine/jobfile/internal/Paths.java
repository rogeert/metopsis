package com.metopsis.engine.jobfile.internal;

/** Builds document paths such as {@code jobs[2].task.input}. */
public final class Paths {

  private Paths() {}

  public static String child(String parent, String key) {
    return parent.isEmpty() ? key : parent + "." + key;
  }

  public static String index(String parent, int index) {
    return parent + "[" + index + "]";
  }
}
