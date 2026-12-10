package com.metopsis.core.command;

/** Stream types as used in FFmpeg stream specifiers. */
public enum StreamType {
  VIDEO("v"),
  /** Video streams that are not attached pictures, thumbnails or cover art. */
  VIDEO_NO_ATTACHED_PICTURES("V"),
  AUDIO("a"),
  SUBTITLE("s"),
  DATA("d"),
  ATTACHMENT("t");

  private final String code;

  StreamType(String code) {
    this.code = code;
  }

  /** The specifier code, e.g. {@code v}. */
  public String code() {
    return code;
  }

  static StreamType fromCode(String code) {
    for (StreamType type : values()) {
      if (type.code.equals(code)) {
        return type;
      }
    }
    throw new IllegalArgumentException("Unknown stream type code: '" + code + "'");
  }
}
