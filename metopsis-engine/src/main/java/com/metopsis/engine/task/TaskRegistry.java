package com.metopsis.engine.task;

import com.metopsis.core.FFmpeg;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Maps payload classes to their handlers. Thread-safe. */
public final class TaskRegistry {

  private final Map<Class<?>, TaskHandler<?>> handlers = new ConcurrentHashMap<>();

  private TaskRegistry() {}

  /** An empty registry. */
  public static TaskRegistry empty() {
    return new TaskRegistry();
  }

  /**
   * {@link FFmpegTask}, {@link WriteFileTask}, {@link WriteMasterTask}, {@link UpdateMasterTask},
   * {@link WriteKeyTask} and {@link EncryptSegmentsTask} handlers.
   */
  public static TaskRegistry withBuiltIns(FFmpeg ffmpeg) {
    return new TaskRegistry()
        .register(new FFmpegTaskHandler(ffmpeg))
        .register(new WriteFileTaskHandler())
        .register(new WriteMasterTaskHandler())
        .register(new UpdateMasterTaskHandler())
        .register(new WriteKeyTaskHandler())
        .register(new EncryptSegmentsTaskHandler());
  }

  public <P extends TaskPayload> TaskRegistry register(TaskHandler<P> handler) {
    TaskHandler<?> previous = handlers.putIfAbsent(handler.payloadType(), handler);
    if (previous != null) {
      throw new IllegalArgumentException("A handler for " + handler.payloadType().getSimpleName() + " is already registered");
    }
    return this;
  }

  public boolean supports(TaskPayload payload) {
    return handlers.containsKey(payload.getClass());
  }

  /** Runs {@code payload} with its handler. */
  public void execute(TaskPayload payload, TaskContext context) throws Exception {
    TaskHandler<?> handler =
        Optional.ofNullable(handlers.get(payload.getClass()))
            .orElseThrow(() -> new IllegalStateException("No handler for task type '" + payload.type() + "'"));
    invoke(handler, payload, context);
  }

  private static <P extends TaskPayload> void invoke(TaskHandler<P> handler, TaskPayload payload, TaskContext context)
      throws Exception {
    handler.execute(handler.payloadType().cast(payload), context);
  }
}
