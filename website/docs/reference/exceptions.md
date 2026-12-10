---
sidebar_position: 2
title: Exceptions
---

# Exceptions

Every Metopsis exception is unchecked and extends `com.metopsis.core.MetopsisException`. A single
`catch (MetopsisException e)` therefore covers the libraries, while programming errors (`NullPointerException`,
`IllegalArgumentException` from a compact constructor) stay distinct.

| Where | Thrown when |
|---|---|
| `FFmpegBinary.locate()` / `requireVersion` | FFmpeg or ffprobe is missing, or the build is older than required |
| `FFprobe.probe` | ffprobe fails or times out, or its output cannot be read |
| `ExecutionResult.orThrow()` | the result is `Failed`, `Cancelled` or `TimedOut` |
| `HlsPlanner.plan` | the request cannot be planned. For example, HDR on a GPU profile |
| `Requirements.requireSatisfiedBy` | the FFmpeg build lacks an encoder or filter the plan needs |
| `HlsPackager.run` | a step failed. The message names the step (for example "Step 'master' failed: …") |
| `PlaylistParser` | a playlist contains a tag or attribute that the strict model does not support. The message gives its line |
| `JobFileException` | a job file is invalid. `problems()` lists every `Problem(path, message)` at once |

## Interrupts

Blocking methods declare `InterruptedException`. Never swallow it:

```java
try {
  ffmpeg.run(command).orThrow();
} catch (InterruptedException e) {
  Thread.currentThread().interrupt();   // keep the flag: the caller (or the engine) is stopping
  throw new CancellationException("stopped");
}
```

Inside a `TaskHandler`, simply declare `throws Exception` and let it propagate. The engine records the job
as cancelled, timed out or failed, depending on why its thread was interrupted.
