---
sidebar_position: 4
title: Custom task types
---

# Custom task types

A task type has two parts:

- **a payload record**, which says what to do as data;
- **a handler**, which does it.

The engine schedules, retries, times out and cancels your tasks exactly as it does FFmpeg ones.

```java title="CustomTask.java"
import com.metopsis.core.command.LogLevel;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobProgress;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.json.JsonPayloadCodec;
import com.metopsis.engine.task.TaskContext;
import com.metopsis.engine.task.TaskHandler;
import com.metopsis.engine.task.TaskPayload;
import com.metopsis.engine.task.TaskRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

public class CustomTask {

  /** What the job does, as data: a record, so it can be stored, shown and resubmitted. */
  public record PublishTask(Path directory, Path target) implements TaskPayload {
    @Override public String type() { return "publish"; }
  }

  /** How it is done. Idempotent (a retry runs it again) and interruptible (cancel, timeout). */
  public static final class PublishHandler implements TaskHandler<PublishTask> {
    @Override public Class<PublishTask> payloadType() { return PublishTask.class; }

    @Override
    public void execute(PublishTask task, TaskContext context) throws Exception {
      List<Path> files;
      try (var listing = Files.list(task.directory())) {
        files = listing.toList();
      }
      Files.createDirectories(task.target());
      for (int i = 0; i < files.size(); i++) {
        if (Thread.interrupted()) throw new InterruptedException();
        Path file = files.get(i);
        Files.copy(file, task.target().resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        context.reportProgress(JobProgress.of(100.0 * (i + 1) / files.size(), file.getFileName().toString()));
      }
      context.log(LogLevel.INFO, "published " + files.size() + " files");
    }
  }

  public static void main(String[] args) throws Exception {
    TaskRegistry tasks = TaskRegistry.empty().register(new PublishHandler());

    // so a listener can store it as JSON, next to the built-in payloads
    JsonPayloadCodec codec = JsonPayloadCodec.withBuiltIns().register("publish", PublishTask.class,
        t -> Map.of("directory", t.directory().toString(), "target", t.target().toString()),
        m -> new PublishTask(Path.of((String) m.get("directory")), Path.of((String) m.get("target"))));

    try (JobEngine engine = JobEngine.builder().tasks(tasks).build()) {
      var job = engine.submit(JobSpec.of("Publish heat", new PublishTask(Path.of("/media/hls/heat"), Path.of("/srv/www/heat"))));
      System.out.println(codec.encode(job.spec().payload()).json());
      System.out.println(engine.whenDone(job.id()).join().status());
    }
  }
}
```

## Rules for handlers

- **Idempotent.** A retry calls `execute` again with the same payload. Write to a temporary name and move
  the result into place, or overwrite, so a second run doesn't fail on the first run's leftovers.
- **Interruptible.** Cancel, timeout and shutdown interrupt the handler's thread. Blocking JDK calls throw
  `InterruptedException`. In a loop, check `Thread.interrupted()` yourself, and never swallow the
  interrupt.
- **Failing is throwing.** Return normally on success. Any exception fails the attempt, and its message
  becomes the job's error.
- **Reporting.** Use `context.reportProgress(JobProgress.of(percent, detail))` and
  `context.log(level, message)`. Log lines go to the job's log tail and to listeners' `onLog`.
- **Context.** `TaskContext` also gives `jobId()`, `attempt()`, `group()` and `labels()`, so you can name
  outputs or decide what an attempt should redo.
- **Running FFmpeg from a handler.** Use the `FFmpeg` instance you injected into the handler, and keep the
  `Execution` in try-with-resources. Interrupting your thread then stops FFmpeg too.

## Registering

```java
TaskRegistry tasks = TaskRegistry.withBuiltIns(ffmpeg)   // ffmpeg, HLS steps, write-key, …
    .register(new PublishHandler())
    .register(new NotifyHandler(httpClient));
```

Each payload type has exactly one handler. To show the payloads in a UI or store them, register them in your
`JsonPayloadCodec` too.
