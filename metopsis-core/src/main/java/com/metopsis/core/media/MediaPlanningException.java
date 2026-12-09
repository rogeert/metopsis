package com.metopsis.core.media;

import com.metopsis.core.MetopsisException;

/** A request cannot be turned into a plan (unsupported combination, unusable source, ...). */
public class MediaPlanningException extends MetopsisException {

  public MediaPlanningException(String message) {
    super(message);
  }
}
