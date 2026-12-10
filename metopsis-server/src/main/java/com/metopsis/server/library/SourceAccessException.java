package com.metopsis.server.library;

import com.metopsis.core.MetopsisException;
import java.util.Objects;

/** A path in a media root that cannot be opened, and why: a server maps the reason to a status. */
public final class SourceAccessException extends MetopsisException {

  /** Why a path was refused. */
  public enum Reason {
    /** No such root, file or folder. */
    NOT_FOUND,
    /** {@code ..}, an absolute path, or a link leading out of the root. */
    OUTSIDE_ROOT,
    /** A file where a folder was expected, or the reverse. */
    NOT_A_FOLDER,
    /** Not a media file: only video, audio and subtitle files are inspected. */
    NOT_MEDIA,
    /** It exists but cannot be read. */
    UNREADABLE
  }

  private final Reason reason;

  public SourceAccessException(Reason reason, String message) {
    super(message);
    this.reason = Objects.requireNonNull(reason);
  }

  public Reason reason() {
    return reason;
  }
}
