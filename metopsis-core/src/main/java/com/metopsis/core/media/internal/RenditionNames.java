package com.metopsis.core.media.internal;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Unique names for the renditions of one package: folder names safe on every file system, and the
 * names players show. One instance per set of siblings (the ladder, the audio tracks, ...).
 */
public final class RenditionNames {

  private static final Pattern UNSAFE = Pattern.compile("[^A-Za-z0-9_-]");
  private static final Pattern WINDOWS_RESERVED = Pattern.compile("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])");

  private final Set<String> folders = new HashSet<>();
  private final Set<String> displays = new HashSet<>();

  public RenditionNames() {}

  /**
   * A folder name: unsafe characters become {@code _}, a name Windows reserves gets a {@code _},
   * and a second {@code it} becomes {@code it-2}. Unique ignoring case: Windows and macOS would
   * merge {@code HD} and {@code hd}.
   */
  public String folder(String base) {
    String safe = UNSAFE.matcher(base.strip()).replaceAll("_");
    if (WINDOWS_RESERVED.matcher(safe).matches()) {
      safe = safe + "_";
    }
    String name = safe;
    for (int n = 2; !folders.add(name.toLowerCase(Locale.ROOT)); n++) {
      name = safe + "-" + n;
    }
    return name;
  }

  /**
   * A name shown in player menus: {@code Italian 2} for a second {@code Italian}. A double quote
   * becomes a single one: it cannot appear in a playlist's quoted string.
   */
  public String display(String base) {
    String safe = base.replace('"', '\'');
    String name = safe;
    for (int n = 2; !displays.add(name); n++) {
      name = safe + " " + n;
    }
    return name;
  }
}
