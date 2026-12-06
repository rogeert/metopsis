package com.metopsis.core.internal.process;

import com.metopsis.core.execution.LogLine;
import java.util.ArrayDeque;
import java.util.List;

/** A bounded, thread-safe buffer of the most recent log lines. */
final class LogTail {

  private final int capacity;
  private final ArrayDeque<LogLine> lines;

  LogTail(int capacity) {
    this.capacity = capacity;
    this.lines = new ArrayDeque<>(Math.min(capacity, 256));
  }

  synchronized void add(LogLine line) {
    if (lines.size() == capacity) {
      lines.removeFirst();
    }
    lines.addLast(line);
  }

  synchronized List<LogLine> snapshot() {
    return List.copyOf(lines);
  }
}
