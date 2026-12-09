package com.metopsis.engine;

/**
 * Receives job events, in order, on a single dispatcher thread owned by the engine. A slow listener
 * delays other listeners but never the jobs themselves. Exceptions are logged and swallowed.
 * Progress events are throttled per job (see {@link EngineConfig#progressInterval()}).
 */
@FunctionalInterface
public interface JobEventListener {

  void onEvent(JobEvent event);
}
