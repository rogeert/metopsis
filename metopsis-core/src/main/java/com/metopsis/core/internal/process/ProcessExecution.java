package com.metopsis.core.internal.process;

import com.metopsis.core.MetopsisException;
import com.metopsis.core.execution.Execution;
import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.ExecutionResult;
import com.metopsis.core.execution.LogLine;
import com.metopsis.core.execution.Progress;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Supervises one external process:
 *
 * <ul>
 *   <li>stdout and stderr are drained continuously ({@link PipeDrainer}), so the process can never
 *       block on a full pipe; stdout goes to a {@link StdoutHandler}, stderr to the {@link
 *       StderrLog};
 *   <li>stopping is a {@link StopEscalation}: {@code q} on stdin → SIGTERM → forced kill of the
 *       process tree;
 *   <li>the result is published only after both pipes are drained, so the log tail and the last
 *       progress are complete.
 * </ul>
 */
public final class ProcessExecution implements Execution {

  /** What the process writes to stdout. */
  public enum StdoutMode {
    /** FFmpeg {@code -progress pipe:1} key/value blocks. */
    PROGRESS,
    /** Arbitrary text, collected for {@link #capturedStdout()} (FFprobe JSON, {@code -encoders}). */
    CAPTURE;

    StdoutHandler handler(ExecutionOptions options, ListenerGuard guard) {
      return switch (this) {
        case PROGRESS -> new StdoutHandler.ProgressStdout(options.progressListener(), guard);
        case CAPTURE -> new StdoutHandler.CapturedStdout();
      };
    }
  }

  private enum StopReason {
    CANCELLED,
    TIMED_OUT
  }

  private static final Logger LOG = LoggerFactory.getLogger(ProcessExecution.class);
  private static final Duration PIPE_DRAIN_TIMEOUT = Duration.ofSeconds(5);
  private static final Executor VIRTUAL = task -> Thread.ofVirtual().name("metopsis-process-exit").start(task);

  private final List<String> commandLine;
  private final ExecutionOptions options;
  private final Process process;
  private final long startNanos = System.nanoTime();
  private final StdoutHandler stdout;
  private final StderrLog stderr;
  private final PipeDrainer stdoutDrainer;
  private final PipeDrainer stderrDrainer;
  private final StopEscalation stopping;
  private final AtomicReference<StopReason> stopReason = new AtomicReference<>();
  private final CompletableFuture<ExecutionResult> result = new CompletableFuture<>();

  private ProcessExecution(List<String> commandLine, ExecutionOptions options, StdoutMode mode, Process process) {
    this.commandLine = List.copyOf(commandLine);
    this.options = options;
    this.process = process;
    ListenerGuard guard = new ListenerGuard(process.pid());
    this.stdout = mode.handler(options, guard);
    this.stderr = new StderrLog(process.pid(), options.logTailSize(), options.logListener(), guard);
    String prefix = "metopsis-" + process.pid();
    this.stdoutDrainer = new PipeDrainer(prefix + "-stdout", process.getInputStream(), stdout::accept);
    this.stderrDrainer = new PipeDrainer(prefix + "-stderr", process.getErrorStream(), stderr::accept);
    this.stopping = new StopEscalation(process, options.gracePeriod());
  }

  /** Starts {@code commandLine} and begins supervising it. */
  public static ProcessExecution start(List<String> commandLine, ExecutionOptions options, StdoutMode stdoutMode) {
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
    if (!stdout.keepsStdinOpen()) {
      stopping.closeStdin();
    }
    LOG.debug("Started pid {}: {}", process.pid(), CommandLines.toDisplayString(commandLine));
    stdoutDrainer.start();
    stderrDrainer.start();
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
    return stdout instanceof StdoutHandler.ProgressStdout progress ? progress.last() : Optional.empty();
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
        stopping.killTree(); // the caller wants out now; skip the grace period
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
    if (!(stdout instanceof StdoutHandler.CapturedStdout captured)) {
      throw new IllegalStateException("stdout was not captured");
    }
    if (!result.isDone()) {
      throw new IllegalStateException("Process has not exited yet");
    }
    return captured.text();
  }

  // ---- stopping --------------------------------------------------------------------------------

  private void stop(StopReason reason) {
    if (!process.isAlive() || !stopReason.compareAndSet(null, reason)) {
      return;
    }
    LOG.debug("Stopping pid {} ({})", process.pid(), reason);
    stopping.start();
  }

  private void startWatchdog(Duration timeout) {
    Thread.ofVirtual().name("metopsis-" + process.pid() + "-watchdog").start(() -> {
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

  // ---- completion ------------------------------------------------------------------------------

  private void complete() {
    try {
      stdoutDrainer.await(PIPE_DRAIN_TIMEOUT, process.pid());
      stderrDrainer.await(PIPE_DRAIN_TIMEOUT, process.pid());
      ProcessReaper.unregister(process);
      ExecutionResult outcome = outcome();
      LOG.debug("pid {} finished: {} (exit {}, {})",
          process.pid(), outcome.getClass().getSimpleName(), process.exitValue(), outcome.elapsed());
      result.complete(outcome);
    } catch (Throwable t) {
      result.completeExceptionally(t);
    }
  }

  private ExecutionResult outcome() {
    Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);
    List<LogLine> tail = stderr.tail();
    Optional<Progress> progress = lastProgress();
    StopReason reason = stopReason.get();
    if (reason == StopReason.CANCELLED) {
      return new ExecutionResult.Cancelled(commandLine, elapsed, tail, progress);
    }
    if (reason == StopReason.TIMED_OUT) {
      return new ExecutionResult.TimedOut(options.timeout().orElseThrow(), commandLine, elapsed, tail, progress);
    }
    int exitCode = process.exitValue();
    return exitCode == 0 && !stderr.fatalLogged()
        ? new ExecutionResult.Succeeded(commandLine, elapsed, tail, progress)
        : new ExecutionResult.Failed(exitCode, commandLine, elapsed, tail, progress);
  }
}
