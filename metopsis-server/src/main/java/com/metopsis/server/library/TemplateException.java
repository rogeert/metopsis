package com.metopsis.server.library;

import com.metopsis.core.MetopsisException;

/** A layout template that cannot be parsed, or cannot place a given title. */
public final class TemplateException extends MetopsisException {

  private final String template;
  private final int position;
  private final String problem;

  /** @param position the 0-based character the problem is at, or -1 when it is not at one */
  public TemplateException(String template, int position, String problem) {
    super("layout \"" + template + "\"" + (position >= 0 ? " at " + (position + 1) : "") + ": " + problem);
    this.template = template;
    this.position = position;
    this.problem = problem;
  }

  /** The problem alone, without the template: for a form that shows it under the field. */
  public String problem() {
    return problem;
  }

  public String template() {
    return template;
  }

  /** 0-based, or -1 when the problem is not at a character (an unknown value when rendering). */
  public int position() {
    return position;
  }
}
