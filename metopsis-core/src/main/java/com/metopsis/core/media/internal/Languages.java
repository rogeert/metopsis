package com.metopsis.core.media.internal;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** ISO 639-2 (container tags) to RFC 5646 (HLS {@code LANGUAGE}) and display names. */
public final class Languages {

  private static final Map<String, String> ISO3_TO_ISO2 = new HashMap<>();

  static {
    for (String iso2 : Locale.getISOLanguages()) {
      try {
        ISO3_TO_ISO2.put(Locale.of(iso2).getISO3Language(), iso2);
      } catch (java.util.MissingResourceException ignored) {
        // no 3-letter code for this language
      }
    }
    // ISO 639-2/B bibliographic codes that differ from the terminology codes Java uses
    Map.of("fre", "fr", "ger", "de", "dut", "nl", "chi", "zh", "cze", "cs", "gre", "el", "per", "fa",
            "rum", "ro", "slo", "sk", "alb", "sq")
        .forEach(ISO3_TO_ISO2::putIfAbsent);
  }

  private Languages() {}

  /** {@code ita} → {@code it}; two-letter codes pass through; {@code und} and unknown → empty. */
  public static Optional<String> toRfc5646(String code) {
    if (code == null || code.isBlank()) {
      return Optional.empty();
    }
    String c = code.trim().toLowerCase(Locale.ROOT);
    if (c.equals("und") || c.equals("zxx") || c.equals("mis") || c.equals("mul")) {
      return Optional.empty();
    }
    if (c.length() == 2) {
      return Optional.of(c);
    }
    return Optional.ofNullable(ISO3_TO_ISO2.get(c));
  }

  /** English display name, e.g. {@code Italian}; empty if the language is unknown. */
  public static Optional<String> displayName(String code) {
    return toRfc5646(code)
        .map(tag -> Locale.forLanguageTag(tag).getDisplayLanguage(Locale.ENGLISH))
        .filter(name -> !name.isBlank());
  }
}
