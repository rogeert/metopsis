package com.metopsis.core.internal.json;

import com.metopsis.core.MetopsisException;

/** Malformed or unexpected JSON. */
public final class JsonException extends MetopsisException {

  public JsonException(String message) {
    super(message);
  }
}
