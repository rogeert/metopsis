package com.metopsis.core.internal.process;

import com.metopsis.core.command.LogLevel;
import com.metopsis.core.execution.LogListener;
import com.metopsis.core.execution.LogLine;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * FFmpeg's stderr: each line is parsed, kept in the tail, forwarded to SLF4J and to the caller's
 * listener, and checked for {@code fatal}/{@code panic}, which mean failure whatever the exit code.
 *
 * <p>Lines go to the logger {@code com.metopsis.ffmpeg} one level below FFmpeg's severity (error →
 * WARN, warning → INFO, info → DEBUG, more verbose → TRACE): a failure is reported through the
 * result, and FFmpeg logs recoverable decoding glitches at error level.
 */
final class StderrLog {

  private static final Logger FFMPEG_LOG = LoggerFactory.getLogger("com.metopsis.ffmpeg");

  private final long pid;
  private final LogTail tail;
  private final LogListener listener;
  private final ListenerGuard guard;
  /** FFmpeg exits 0 on some refusals (e.g. -n with an existing output) after logging at fatal. */
  private volatile boolean fatalLogged;

  StderrLog(long pid, int tailSize, LogListener listener, ListenerGuard guard) {
    this.pid = pid;
    this.tail = new LogTail(tailSize);
    this.listener = listener;
    this.guard = guard;
  }

  void accept(String raw) {
    LogLine line = LogLineParser.parse(raw);
    if (line.level() == LogLevel.FATAL || line.level() == LogLevel.PANIC) {
      fatalLogged = true;
    }
    tail.add(line);
    forward(line);
    guard.run("Log", () -> listener.onLog(line));
  }

  boolean fatalLogged() {
    return fatalLogged;
  }

  List<LogLine> tail() {
    return tail.snapshot();
  }

  private void forward(LogLine line) {
    switch (line.level()) {
      case QUIET, PANIC, FATAL, ERROR -> FFMPEG_LOG.warn("[{}] {}", pid, line);
      case WARNING -> FFMPEG_LOG.info("[{}] {}", pid, line);
      case INFO -> FFMPEG_LOG.debug("[{}] {}", pid, line);
      case VERBOSE, DEBUG, TRACE -> FFMPEG_LOG.trace("[{}] {}", pid, line);
    }
  }
}
