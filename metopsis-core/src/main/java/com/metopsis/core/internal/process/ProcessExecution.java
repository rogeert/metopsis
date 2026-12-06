package com.metopsis.core.internal.process;

import com.metopsis.core.MetopsisException;
import com.metopsis.core.command.LogLevel;
import com.metopsis.core.execution.Execution;
import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.ExecutionResult;
import com.metopsis.core.execution.LogLine;
import com.metopsis.core.execution.Progress;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Supervises one external process.
 *
 * <ul>
 *   <li>stdout and stderr are drained continuously on dedicated virtual threads, so the process can
 *       never block on a full pipe;
 *   <li>stopping escalates {@code q} on stdin → SIGTERM → forced kill of the process tree, each step
 *       separated by the grace period;
 *   <li>the result is published only after both streams are fully drained, so the log tail and
 *       last progress are complete.
 * </ul>
 *
 * <p>FFmpeg's own log lines are forwarded to the SLF4J logger {@code com.metopsis.ffmpeg} one level
 * below FFmpeg's severity (error → WARN, warning → INFO, info → DEBUG, more verbose → TRACE): a
 * failure is reported through the {@link ExecutionResult}, and FFmpeg logs recoverable decoding
 * glitches at error level.
 */
public final class ProcessExecution implements Execution {

  /** What the process writes to stdout. */
  public enum StdoutMode {
    /** FFmpeg {@code -progress pipe:1} key/value blocks. */
    PROGRESS,
    /** Arbitrary text, collected for {@link #capturedStdout()} (FFprobe JSON, {@code -encoders}). */
    CAPTURE
  }

  private enum StopReason {
    CANCELLED,
    TIMED_OUT
  }

  private static final Logger LOG = LoggerFactory.getLogger(ProcessExecution.class);
  private static final Logger FFMPEG_LOG = LoggerFactory.getLogger("com.metopsis.ffmpeg");
  private static final Duration READER_JOIN_TIMEOUT = Duration.ofSeconds(5);
  private static final Executor VIRTUAL =
      task -> Thread.ofVirtual().name("metopsis-process-exit").start(task);

  private final List<String> commandLine;
  private final ExecutionOptions options;
  private final StdoutMode stdoutMode;
  private final Process process;
  private final long startNanos;
  private final LogTail logTail;
  private final StringBuilder captured = new StringBuilder();
  private final AtomicReference<StopReason> stopReason = new AtomicReference<>();
  private final AtomicReference<Progress> lastProgress = new AtomicReference<>();
  private final CompletableFuture<ExecutionResult> result = new CompletableFuture<>();
  private final AtomicBoolean listenerFailureReported = new AtomicBoolean();
  /** FFmpeg exits 0 on some refusals (e.g. -n with an existing output) after logging at fatal. */
  private final AtomicBoolean fatalLogged = new AtomicBoolean();
  private final Thread stdoutReader;
  private final Thread stderrReader;

  private ProcessExecution(
      List<String> commandLine, ExecutionOptions options, StdoutMode stdoutMode, Process process) {
    this.commandLine = List.copyOf(commandLine);
    this.options = options;
    this.stdoutMode = stdoutMode;
    this.process = process;
    this.startNanos = System.nanoTime();
    this.logTail = new LogTail(options.logTailSize());
    String prefix = "metopsis-" + process.pid();
    this.stdoutReader =
        Thread.ofVirtual().name(prefix + "-stdout").unstarted(() -> drain(process.getInputStream(), stdoutConsumer()));
    this.stderrReader =
        Thread.ofVirtual().name(prefix + "-stderr").unstarted(() -> drain(process.getErrorStream(), this::onStderrLine));
  }

  /** Starts {@code commandLine} and begins supervising it. */
  public static ProcessExecution start(
      List<String> commandLine, ExecutionOptions options, StdoutMode stdoutMode) {
    if (commandLine.isEmpty()) {
      throw new IllegalArgumentException("Empty command line");
    }
    ProcessBuilder builder = new ProcessBuilder(commandLine);
    options.workingDirectory().ifPresent(dir -> builder.directory(dir.toFile()));
    builder.environment().putAll(options.environment());
    Process process;
    try {
      process = builder.start();
    } catch (IOException e) {
      throw new MetopsisException("Failed to start " + commandLine.getFirst(), e);
    }
    ProcessExecution execution = new ProcessExecution(commandLine, options, stdoutMode, process);
    execution.supervise();
    return execution;
  }

  private void supervise() {
    if (options.destroyOnJvmExit()) {
      ProcessReaper.register(process);
    }
    if (stdoutMode == StdoutMode.CAPTURE) {
      closeStdin(); // nothing will be sent; give the process EOF right away
    }
    LOG.debug("Started pid {}: {}", process.pid(), CommandLines.toDisplayString(commandLine));
    stdoutReader.start();
    stderrReader.start();
    options.timeout().ifPresent(this::startWatchdog);
    process.onExit().thenRunAsync(this::complete, VIRTUAL);
  }

  // ---- Execution -------------------------------------------------------------------------------

  @Override
  public long pid() {
    return process.pid();
  }

  @Override
  public List<String> commandLine() {
    return commandLine;
  }

  @Override
  public boolean isAlive() {
    return process.isAlive();
  }

  @Override
  public Optional<Progress> lastProgress() {
    return Optional.ofNullable(lastProgress.get());
  }

  @Override
  public void cancel() {
    stop(StopReason.CANCELLED);
  }

  @Override
  public CompletableFuture<ExecutionResult> onExit() {
    return result.copy();
  }

  @Override
  public ExecutionResult await() throws InterruptedException {
    try {
      return result.get();
    } catch (InterruptedException e) {
      cancel();
      throw e;
    } catch (ExecutionException e) {
      throw new MetopsisException("Supervision of pid " + pid() + " failed", e.getCause());
    }
  }

  @Override
  public void close() {
    cancel();
    boolean interrupted = false;
    while (true) {
      try {
        result.get();
        break;
      } catch (InterruptedException e) {
        interrupted = true;
        killTree(); // the caller wants out now; skip the grace period
      } catch (ExecutionException e) {
        break;
      }
    }
    if (interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  /** stdout text, available once the process has exited; only for {@link StdoutMode#CAPTURE}. */
  public String capturedStdout() {
    if (stdoutMode != StdoutMode.CAPTURE) {
      throw new IllegalStateException("stdout was not captured");
    }
    if (!result.isDone()) {
      throw new IllegalStateException("Process has not exited yet");
    }
    synchronized (captured) {
      return captured.toString();
    }
  }

  // ---- stopping --------------------------------------------------------------------------------

  private void stop(StopReason reason) {
    if (!process.isAlive() || !stopReason.compareAndSet(null, reason)) {
      return;
    }
    LOG.debug("Stopping pid {} ({})", process.pid(), reason);
    Thread.ofVirtual().name("metopsis-" + process.pid() + "-stop").start(this::escalate);
  }

  private void escalate() {
    requestQuit();
    if (waitForExit(options.gracePeriod())) {
      return;
    }
    LOG.warn("pid {} did not stop within {} after 'q'; sending SIGTERM", process.pid(), options.gracePeriod());
    process.destroy();
    if (waitForExit(options.gracePeriod())) {
      return;
    }
    LOG.warn("pid {} ignored SIGTERM; killing process tree", process.pid());
    killTree();
  }

  /** FFmpeg's interactive quit: stops reading input, flushes encoders, finalizes outputs. */
  private void requestQuit() {
    try {
      OutputStream stdin = process.getOutputStream();
      stdin.write('q');
      stdin.flush();
      stdin.close();
    } catch (IOException e) {
      LOG.trace("Could not send 'q' to pid {} (stdin closed)", process.pid());
    }
  }

  private void closeStdin() {
    try {
      process.getOutputStream().close();
    } catch (IOException e) {
      LOG.trace("Could not close stdin of pid {}", process.pid());
    }
  }

  private boolean waitForExit(Duration duration) {
    try {
      return process.waitFor(duration.toNanos(), TimeUnit.NANOSECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      killTree();
      return true;
    }
  }

  private void killTree() {
    process.descendants().forEach(ProcessHandle::destroyForcibly);
    process.destroyForcibly();
  }

  private void startWatchdog(Duration timeout) {
    Thread.ofVirtual()
        .name("metopsis-" + process.pid() + "-watchdog")
        .start(
            () -> {
              try {
                if (!process.waitFor(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
                  LOG.info("pid {} exceeded its timeout of {}", process.pid(), timeout);
                  stop(StopReason.TIMED_OUT);
                }
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            });
  }

  // ---- stream draining -------------------------------------------------------------------------

  private Consumer<String> stdoutConsumer() {
    return switch (stdoutMode) {
      case PROGRESS -> {
        ProgressParser parser = new ProgressParser(this::onProgress);
        yield parser::accept;
      }
      case CAPTURE -> line -> {
        synchronized (captured) {
          captured.append(line).append('\n');
        }
      };
    };
  }

  private void onProgress(Progress progress) {
    lastProgress.set(progress);
    try {
      options.progressListener().onProgress(progress);
    } catch (RuntimeException e) {
      reportListenerFailure("Progress", e);
    }
  }

  private void onStderrLine(String raw) {
    LogLine line = LogLineParser.parse(raw);
    if (line.level() == LogLevel.FATAL || line.level() == LogLevel.PANIC) {
      fatalLogged.set(true);
    }
    logTail.add(line);
    forwardToSlf4j(line);
    try {
      options.logListener().onLog(line);
    } catch (RuntimeException e) {
      reportListenerFailure("Log", e);
    }
  }

  /** A broken listener must neither stall FFmpeg nor flood the log: warn once, then debug. */
  private void reportListenerFailure(String kind, RuntimeException e) {
    if (listenerFailureReported.compareAndSet(false, true)) {
      LOG.warn("{} listener failed for pid {}; further listener failures are logged at DEBUG", kind, process.pid(), e);
    } else {
      LOG.debug("{} listener failed again for pid {}: {}", kind, process.pid(), e.toString());
    }
  }

  private void forwardToSlf4j(LogLine line) {
    long pid = process.pid();
    switch (line.level()) {
      case QUIET, PANIC, FATAL, ERROR -> FFMPEG_LOG.warn("[{}] {}", pid, line);
      case WARNING -> FFMPEG_LOG.info("[{}] {}", pid, line);
      case INFO -> FFMPEG_LOG.debug("[{}] {}", pid, line);
      case VERBOSE, DEBUG, TRACE -> FFMPEG_LOG.trace("[{}] {}", pid, line);
    }
  }

  private static void drain(InputStream stream, Consumer<String> consumer) {
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        consumer.accept(line);
      }
    } catch (IOException e) {
      // Stream closed because the process died; nothing left to read.
      LOG.trace("Stream closed: {}", e.getMessage());
    } catch (UncheckedIOException e) {
      LOG.trace("Stream closed: {}", e.getMessage());
    }
  }

  // ---- completion ------------------------------------------------------------------------------

  private void complete() {
    try {
      joinReader(stdoutReader);
      joinReader(stderrReader);
      ProcessReaper.unregister(process);
      ExecutionResult outcome = buildResult();
      LOG.debug(
          "pid {} finished: {} (exit {}, {})",
          process.pid(),
          outcome.getClass().getSimpleName(),
          process.exitValue(),
          outcome.elapsed());
      result.complete(outcome);
    } catch (Throwable t) {
      result.completeExceptionally(t);
    }
  }

  private void joinReader(Thread reader) {
    try {
      if (!reader.join(READER_JOIN_TIMEOUT)) {
        // A grandchild may still hold the pipe open; don't hang the result on it.
        LOG.warn("{} still open {} after exit of pid {}", reader.getName(), READER_JOIN_TIMEOUT, process.pid());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private ExecutionResult buildResult() {
    Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);
    List<LogLine> tail = logTail.snapshot();
    Optional<Progress> progress = lastProgress();
    StopReason reason = stopReason.get();
    if (reason == StopReason.CANCELLED) {
      return new ExecutionResult.Cancelled(commandLine, elapsed, tail, progress);
    }
    if (reason == StopReason.TIMED_OUT) {
      return new ExecutionResult.TimedOut(options.timeout().orElseThrow(), commandLine, elapsed, tail, progress);
    }
    int exitCode = process.exitValue();
    return exitCode == 0 && !fatalLogged.get()
        ? new ExecutionResult.Succeeded(commandLine, elapsed, tail, progress)
        : new ExecutionResult.Failed(exitCode, commandLine, elapsed, tail, progress);
  }
}
