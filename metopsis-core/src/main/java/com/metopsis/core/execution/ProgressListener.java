package com.metopsis.core.execution;

/**
 * Receives progress reports, roughly twice per second, on the thread that drains FFmpeg's stdout.
 * Implementations must return quickly; a listener that blocks stalls FFmpeg once the pipe buffer
 * is full. Exceptions are logged and swallowed.
 */
@FunctionalInterface
public interface ProgressListener {

  ProgressListener NONE = progress -> {};

  void onProgress(Progress progress);
}
