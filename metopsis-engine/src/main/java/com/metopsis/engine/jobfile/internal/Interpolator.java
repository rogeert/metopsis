package com.metopsis.engine.jobfile.internal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces {@code ${name}} with a variable and {@code ${env:NAME}} with an environment variable in
 * every string of a YAML tree. <code>$${</code> produces a literal <code>${</code>.
 */
public final class Interpolator {

  private static final Pattern REFERENCE = Pattern.compile("\\$\\$\\{|\\$\\{([^}]*)}");

  private final Map<String, String> variables;
  private final Function<String, String> environment;
  private final Problems problems;

  public Interpolator(Map<String, String> variables, Function<String, String> environment, Problems problems) {
    this.variables = variables;
    this.environment = environment;
    this.problems = problems;
  }

  public Object resolve(Object node, String path) {
    if (node instanceof String s) {
      return resolveString(s, path);
    }
    if (node instanceof Map<?, ?> map) {
      Map<String, Object> out = new LinkedHashMap<>();
      map.forEach((k, v) -> out.put(String.valueOf(k), resolve(v, Paths.child(path, String.valueOf(k)))));
      return out;
    }
    if (node instanceof List<?> list) {
      List<Object> out = new ArrayList<>();
      for (int i = 0; i < list.size(); i++) {
        out.add(resolve(list.get(i), path + "[" + i + "]"));
      }
      return out;
    }
    return node;
  }

  public String resolveString(String text, String path) {
    Matcher m = REFERENCE.matcher(text);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String replacement;
      if (m.group(1) == null) {
        replacement = "${";
      } else {
        String name = m.group(1).trim();
        String value =
            name.startsWith("env:") ? environment.apply(name.substring(4)) : variables.get(name);
        if (value == null) {
          problems.add(path, (name.startsWith("env:") ? "environment variable '" + name.substring(4) : "variable '" + name)
              + "' is not defined" + (name.startsWith("env:") ? "" : "; define it under vars: or pass --set " + name + "=..."));
          value = "";
        }
        replacement = value;
      }
      m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
    }
    m.appendTail(sb);
    return sb.toString();
  }
}
