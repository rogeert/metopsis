package com.metopsis.server.library;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Where a title's outputs go, as a path under the library root: {@code movies/{title}[ ({year})]},
 * {@code shows/{show}/s{season:00}/e{episode:00}}.
 *
 * <ul>
 *   <li>{@code {field}} is replaced by the identity's value; {@code {season:00}} pads a number to
 *       as many digits as there are zeros.
 *   <li>{@code [...]} is left out when a field inside it is unknown (a movie without a year). A
 *       field outside brackets must be known, else rendering fails and says so.
 *   <li>{@code /} separates folders. Values never do: a {@code /} or {@code :} in a title becomes
 *       {@code -}, and characters Windows refuses are removed, so a path works on every OS.
 * </ul>
 *
 * <p>Movies know {@code title} and {@code year}; episodes {@code show}, {@code year}, {@code
 * season}, {@code episode} and {@code title} (the episode's). A template is checked when parsed,
 * so a typo fails at startup or in the form, not when a job runs.
 */
public final class LayoutTemplate {

  private static final Map<MediaKind, Set<String>> FIELDS =
      Map.of(
          MediaKind.MOVIE, Set.of("title", "year"),
          MediaKind.EPISODE, Set.of("show", "year", "season", "episode", "title"));
  private static final Set<String> NUMBERS = Set.of("year", "season", "episode");
  private static final Pattern FIELD = Pattern.compile("([a-z]+)(?::(0+))?");
  private static final Pattern ILLEGAL = Pattern.compile("[<>\"|?*\\x00-\\x1F]");
  private static final Pattern WINDOWS_RESERVED = Pattern.compile("(?i)(?:con|prn|aux|nul|com[0-9]|lpt[0-9])(?:\\..*)?");

  private sealed interface Part {}

  private record Literal(String text) implements Part {}

  private record Field(String name, int width) implements Part {}

  private record Section(List<Part> parts) implements Part {}

  private final String text;
  private final MediaKind kind;
  private final boolean singleSegment;
  private final List<Part> parts;

  private LayoutTemplate(String text, MediaKind kind, boolean singleSegment, List<Part> parts) {
    this.text = text;
    this.kind = kind;
    this.singleSegment = singleSegment;
    this.parts = List.copyOf(parts);
  }

  /**
   * A folder template: one or more folders, separated by {@code /}.
   *
   * @throws TemplateException naming the position of the first mistake
   */
  public static LayoutTemplate folder(String text, MediaKind kind) {
    return parse(text, kind, false);
  }

  /**
   * A file name template (no {@code /}): the base name of files extracted from a title, such as
   * {@code {show} - S{season:00}E{episode:00}}.
   *
   * @throws TemplateException naming the position of the first mistake
   */
  public static LayoutTemplate fileName(String text, MediaKind kind) {
    return parse(text, kind, true);
  }

  public String text() {
    return text;
  }

  public MediaKind kind() {
    return kind;
  }

  /**
   * The path for {@code identity}, with {@code /} between folders.
   *
   * @throws TemplateException when a field outside {@code [...]} is unknown, or a folder would be
   *     empty
   * @throws IllegalArgumentException when the identity is of another kind
   */
  public String render(MediaIdentity identity) {
    if (identity.kind() != kind) {
      throw new IllegalArgumentException("a " + name(kind) + " template cannot place a " + name(identity.kind()));
    }
    StringBuilder out = new StringBuilder();
    for (Part part : parts) {
      switch (part) {
        case Literal l -> out.append(l.text());
        case Field f ->
            out.append(value(identity, f).orElseThrow(() -> new TemplateException(
                text, -1, "{" + f.name() + "} is unknown for this " + name(kind) + ": fill it in, or put it in [ ] to leave it out when unknown")));
        case Section o -> renderOptional(identity, o).ifPresent(out::append);
      }
    }
    List<String> segments = new ArrayList<>();
    for (String segment : out.toString().split("/", -1)) {
      String clean = segment.strip().replaceAll("[ .]+$", "");
      if (clean.isEmpty()) {
        throw new TemplateException(text, -1, "the path \"" + out + "\" has an empty folder name");
      }
      segments.add(WINDOWS_RESERVED.matcher(clean).matches() ? clean + "_" : clean);
    }
    return String.join("/", segments);
  }

  private Optional<String> renderOptional(MediaIdentity identity, Section optional) {
    StringBuilder out = new StringBuilder();
    for (Part part : optional.parts()) {
      switch (part) {
        case Literal l -> out.append(l.text());
        case Field f -> {
          Optional<String> v = value(identity, f);
          if (v.isEmpty()) {
            return Optional.empty();
          }
          out.append(v.get());
        }
        case Section o -> throw new IllegalStateException("nested [ ] are refused when parsed");
      }
    }
    return Optional.of(out.toString());
  }

  private static Optional<String> value(MediaIdentity identity, Field field) {
    Optional<Object> raw =
        switch (identity) {
          case MediaIdentity.Movie m ->
              switch (field.name()) {
                case "title" -> Optional.of(m.title());
                case "year" -> m.year().isPresent() ? Optional.of(m.year().getAsInt()) : Optional.empty();
                default -> Optional.empty();
              };
          case MediaIdentity.Episode e ->
              switch (field.name()) {
                case "show" -> Optional.of(e.show());
                case "year" -> e.year().isPresent() ? Optional.of(e.year().getAsInt()) : Optional.empty();
                case "season" -> Optional.of(e.season());
                case "episode" -> Optional.of(e.episode());
                case "title" -> e.title().map(t -> (Object) t);
                default -> Optional.empty();
              };
        };
    return raw.map(v -> v instanceof Integer n ? pad(n, field.width()) : safe((String) v)).filter(s -> !s.isEmpty());
  }

  private static String pad(int n, int width) {
    String digits = Integer.toString(n);
    return digits.length() >= width ? digits : "0".repeat(width - digits.length()) + digits;
  }

  /** A value is one name: it cannot add folders, and keeps only what every file system accepts. */
  private static String safe(String value) {
    String text = value.replace(": ", " - ").replace(':', '-').replace('/', '-').replace('\\', '-');
    return ILLEGAL.matcher(text).replaceAll("").replaceAll("\\s+", " ").strip();
  }

  private static LayoutTemplate parse(String text, MediaKind kind, boolean singleSegment) {
    Objects.requireNonNull(text, "template");
    Objects.requireNonNull(kind, "kind");
    if (text.isBlank()) {
      throw new TemplateException(text, 0, "is empty");
    }
    if (text.startsWith("/") || text.startsWith("\\") || text.matches("^[A-Za-z]:.*")) {
      throw new TemplateException(text, 0, "must be relative to the library root");
    }
    if (text.contains("\\")) {
      throw new TemplateException(text, text.indexOf('\\'), "separates folders with /, not \\");
    }
    if (singleSegment && text.contains("/")) {
      throw new TemplateException(text, text.indexOf('/'), "is a file name: no / in it");
    }
    List<Part> top = new ArrayList<>();
    List<Part> current = top;
    StringBuilder literal = new StringBuilder();
    int optionalStart = -1;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      switch (c) {
        case '{' -> {
          int end = text.indexOf('}', i);
          if (end < 0) {
            throw new TemplateException(text, i, "{ is not closed");
          }
          var m = FIELD.matcher(text.substring(i + 1, end));
          if (!m.matches()) {
            throw new TemplateException(text, i, "{" + text.substring(i + 1, end) + "} is not a field: write {name} or {name:00}");
          }
          String name = m.group(1);
          if (!FIELDS.get(kind).contains(name)) {
            throw new TemplateException(text, i, "{" + name + "} is not a " + name(kind) + " field (known: " + known(kind) + ")");
          }
          if (m.group(2) != null && !NUMBERS.contains(name)) {
            throw new TemplateException(text, i, "{" + name + "} is text: only numbers take :00");
          }
          flush(literal, current);
          current.add(new Field(name, m.group(2) == null ? 0 : m.group(2).length()));
          i = end;
        }
        case '}' -> throw new TemplateException(text, i, "} without {");
        case '[' -> {
          if (optionalStart >= 0) {
            throw new TemplateException(text, i, "[ ] cannot be nested");
          }
          flush(literal, current);
          optionalStart = i;
          current = new ArrayList<>();
        }
        case ']' -> {
          if (optionalStart < 0) {
            throw new TemplateException(text, i, "] without [");
          }
          flush(literal, current);
          if (current.stream().noneMatch(p -> p instanceof Field)) {
            throw new TemplateException(text, optionalStart, "[ ] holds no field, so it is never left out");
          }
          top.add(new Section(List.copyOf(current)));
          current = top;
          optionalStart = -1;
        }
        default -> {
          if (ILLEGAL.matcher(String.valueOf(c)).matches() || c == ':') {
            throw new TemplateException(text, i, "'" + c + "' is not allowed in a file name on every OS");
          }
          literal.append(c);
        }
      }
    }
    if (optionalStart >= 0) {
      throw new TemplateException(text, optionalStart, "[ is not closed");
    }
    flush(literal, top);
    for (String segment : text.split("/", -1)) {
      if (segment.strip().equals("..") || segment.strip().equals(".")) {
        throw new TemplateException(text, text.indexOf(segment), "'" + segment.strip() + "' would leave the folder");
      }
      if (segment.isBlank()) {
        throw new TemplateException(text, text.indexOf("//") >= 0 ? text.indexOf("//") : text.length() - 1, "has an empty folder name");
      }
    }
    return new LayoutTemplate(text, kind, singleSegment, top);
  }

  private static void flush(StringBuilder literal, List<Part> into) {
    if (!literal.isEmpty()) {
      into.add(new Literal(literal.toString()));
      literal.setLength(0);
    }
  }

  private static String known(MediaKind kind) {
    return FIELDS.get(kind).stream().sorted().map(f -> "{" + f + "}").reduce((a, b) -> a + ", " + b).orElseThrow();
  }

  private static String name(MediaKind kind) {
    return kind.name().toLowerCase(Locale.ROOT);
  }

  /** Whether this is a file name template (no folders). */
  public boolean isFileName() {
    return singleSegment;
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof LayoutTemplate t && t.text.equals(text) && t.kind == kind && t.singleSegment == singleSegment;
  }

  @Override
  public int hashCode() {
    return Objects.hash(text, kind, singleSegment);
  }

  @Override
  public String toString() {
    return text;
  }
}
