package com.metopsis.engine;

import com.metopsis.core.MetopsisException;

/** The engine is shutting down or shut down and takes no new work. */
public class EngineStoppedException extends MetopsisException {

  public EngineStoppedException() {
    super("Engine is shut down");
  }
}
