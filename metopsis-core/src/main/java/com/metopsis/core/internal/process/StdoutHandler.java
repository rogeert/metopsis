package com.metopsis.core.internal.process;

import com.metopsis.core.execution.Progress;
import com.metopsis.core.execution.ProgressListener;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/** What a process writes to stdout, and what to do with it. */
sealed interface StdoutHandler {

  void accept(String line);

  /** Whether the process is ever sent anything on stdin; if not, it gets EOF at once. */
  boolean keepsStdinOpen();

  /** FFmpeg {@code -progress pipe:1} key/value blocks, parsed and forwarded. */
  final class ProgressStdout implements StdoutHandler {

    private final ProgressParser parser = new ProgressParser(this::onProgress);
    private final AtomicReference<Progress> last = new AtomicReference<>();
    private final ProgressListener listener;
    private final ListenerGuard guard;

    ProgressStdout(ProgressListener listener, ListenerGuard guard) {
      this.listener = listener;
      this.guard = guard;
    }

    @Override
    public void accept(String line) {
      parser.accept(line);
    }

    /** FFmpeg is stopped with {@code q} on stdin. */
    @Override
    public boolean keepsStdinOpen() {
      return true;
    }

    Optional<Progress> last() {
      return Optional.ofNullable(last.get());
    }

    private void onProgress(Progress progress) {
      last.set(progress);
      guard.run("Progress", () -> listener.onProgress(progress));
    }
  }

  /** Arbitrary text, collected: FFprobe's JSON, {@code ffmpeg -encoders}. */
  final class CapturedStdout implements StdoutHandler {

    private final StringBuilder text = new StringBuilder();

    @Override
    public synchronized void accept(String line) {
      text.append(line).append('\n');
    }

    @Override
    public boolean keepsStdinOpen() {
      return false;
    }

    synchronized String text() {
      return text.toString();
    }
  }
}
