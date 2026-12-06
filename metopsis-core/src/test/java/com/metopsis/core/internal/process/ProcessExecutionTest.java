package com.metopsis.core.internal.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.ExecutionResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Stop escalation against plain POSIX processes, independent of FFmpeg. */
class ProcessExecutionTest {

  private static final ExecutionOptions FAST =
      ExecutionOptions.defaults().withGracePeriod(Duration.ofMillis(300));

  private static void requirePosixShell() {
    assumeTrue(Files.isExecutable(Path.of("/bin/sh")), "needs /bin/sh");
  }

  @Test
  void escalatesToSigtermWhenQuitIsIgnored() throws Exception {
    requirePosixShell();
    // 'sleep' never reads stdin, so 'q' has no effect; SIGTERM ends it.
    try (ProcessExecution execution =
        ProcessExecution.start(List.of("sleep", "30"), FAST, ProcessExecution.StdoutMode.PROGRESS)) {
      execution.cancel();
      ExecutionResult result = execution.onExit().get(10, TimeUnit.SECONDS);
      assertInstanceOf(ExecutionResult.Cancelled.class, result);
      assertTrue(result.elapsed().compareTo(Duration.ofSeconds(5)) < 0);
    }
  }

  @Test
  void killsTheWholeTreeWhenSigtermIsIgnored() throws Exception {
    requirePosixShell();
    ProcessExecution execution =
        ProcessExecution.start(
            List.of("/bin/sh", "-c", "trap '' TERM; sleep 30 & wait"),
            FAST,
            ProcessExecution.StdoutMode.PROGRESS);
    Thread.sleep(200); // let the shell fork its child
    List<ProcessHandle> children = ProcessHandle.of(execution.pid()).orElseThrow().descendants().toList();
    assertFalse(children.isEmpty());

    execution.close();

    assertFalse(execution.isAlive());
    for (ProcessHandle child : children) {
      child.onExit().get(5, TimeUnit.SECONDS);
      assertFalse(child.isAlive(), "orphaned child " + child.pid());
    }
  }

  @Test
  void exitCodeZeroAfterAFatalErrorIsAFailure() throws Exception {
    requirePosixShell();
    try (ProcessExecution execution =
        ProcessExecution.start(
            List.of("/bin/sh", "-c", "echo \"[fatal] File 'x.mp4' already exists. Exiting.\" >&2; exit 0"),
            ExecutionOptions.defaults(),
            ProcessExecution.StdoutMode.PROGRESS)) {
      ExecutionResult.Failed failed = assertInstanceOf(ExecutionResult.Failed.class, execution.await());
      assertEquals(0, failed.exitCode());
      assertEquals("File 'x.mp4' already exists. Exiting.", failed.errorSummary());
    }
  }

  @Test
  void capturesStdoutAndReportsExitCode() throws Exception {
    requirePosixShell();
    try (ProcessExecution execution =
        ProcessExecution.start(
            List.of("/bin/sh", "-c", "echo hello; echo '[error] boom' >&2; exit 3"),
            ExecutionOptions.defaults(),
            ProcessExecution.StdoutMode.CAPTURE)) {
      ExecutionResult.Failed failed = assertInstanceOf(ExecutionResult.Failed.class, execution.await());
      assertEquals(3, failed.exitCode());
      assertEquals("boom", failed.errorSummary());
      assertEquals("hello\n", execution.capturedStdout());
    }
  }
}
