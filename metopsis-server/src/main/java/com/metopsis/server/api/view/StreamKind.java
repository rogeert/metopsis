package com.metopsis.server.api.view;

/** The kind of a source stream; {@code OTHER} covers data and attachments (fonts, cover art). */
public enum StreamKind {
  VIDEO,
  AUDIO,
  SUBTITLE,
  OTHER
}
