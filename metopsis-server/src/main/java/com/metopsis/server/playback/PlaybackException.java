package com.metopsis.server.playback;

import com.metopsis.core.MetopsisException;
import java.util.Objects;

/** A playback request that cannot be served, and why: the API maps the reason to a status. */
public final class PlaybackException extends MetopsisException {

  /** Why. */
  public enum Reason {
    /** No token key or no media root: see {@code metopsis.server.playback}. */
    NOT_CONFIGURED,
    /** No master playlist at that path inside the media root. */
    NOT_FOUND,
    /** A content id, lifetime or address that is not allowed. */
    INVALID,
    /** The media root cannot be read. */
    UNREADABLE
  }

  private final Reason reason;

  public PlaybackException(Reason reason, String message) {
    super(message);
    this.reason = Objects.requireNonNull(reason);
  }

  public Reason reason() {
    return reason;
  }
}
