package com.metopsis.core.execution;

/**
 * Receives FFmpeg log lines on the thread that drains stderr. Same contract as {@link
 * ProgressListener}: return quickly, exceptions are logged and swallowed.
 */
@FunctionalInterface
public interface LogListener {

  LogListener NONE = line -> {};

  void onLog(LogLine line);
}
