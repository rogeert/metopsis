package com.metopsis.engine;

import com.metopsis.core.command.LogLevel;
import com.metopsis.engine.task.TaskContext;
import com.metopsis.engine.task.TaskHandler;
import com.metopsis.engine.task.TaskPayload;
import com.metopsis.engine.task.TaskRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** Test payloads and an instrumented registry. */
final class TestTasks {

  record Sleep(String name, Duration duration) implements TaskPayload {
    @Override
    public String type() {
      return "sleep";
    }
  }

  /** Fails the first {@code failures} executions for {@code key}. */
  record Flaky(String key, int failures) implements TaskPayload {
    @Override
    public String type() {
      return "flaky";
    }
  }

  /** Fails its first execution, then blocks like a {@link Gate} on later ones. */
  record FailThenGate(String key) implements TaskPayload {
    @Override
    public String type() {
      return "fail-then-gate";
    }
  }

  /** Blocks until {@link #release(String)}. */
  record Gate(String key) implements TaskPayload {
    @Override
    public String type() {
      return "gate";
    }
  }

  final List<String> started = new CopyOnWriteArrayList<>();
  final List<String> finished = new CopyOnWriteArrayList<>();
  final Map<String, AtomicInteger> executions = new ConcurrentHashMap<>();
  final AtomicInteger concurrent = new AtomicInteger();
  final AtomicInteger maxConcurrent = new AtomicInteger();
  final Map<String, CountDownLatch> gates = new ConcurrentHashMap<>();
  final Map<String, String> executedBy = new ConcurrentHashMap<>();

  TaskRegistry registry() {
    return TaskRegistry.empty()
        .register(handler(Sleep.class, (p, ctx) -> {
          track(p.name(), () -> {
            long steps = Math.max(1, p.duration().toMillis() / 10);
            for (long i = 0; i < steps; i++) {
              Thread.sleep(10);
              ctx.reportProgress(JobProgress.of(100.0 * (i + 1) / steps, null));
            }
          });
          executedBy.put(p.name(), Thread.currentThread().getName());
        }))
        .register(handler(Flaky.class, (p, ctx) -> {
          int n = executions.computeIfAbsent(p.key(), k -> new AtomicInteger()).incrementAndGet();
          ctx.log(LogLevel.INFO, p.key() + " execution " + n);
          if (n <= p.failures()) {
            ctx.log(LogLevel.ERROR, "boom #" + n);
            throw new IllegalStateException("boom #" + n);
          }
          finished.add(p.key());
        }))
        .register(handler(Gate.class, (p, ctx) -> track(p.key(), () -> gate(p.key()).await())))
        .register(handler(FailThenGate.class, (p, ctx) -> {
          int n = executions.computeIfAbsent(p.key() + "#runs", k -> new AtomicInteger()).incrementAndGet();
          if (n == 1) {
            throw new IllegalStateException("first attempt fails");
          }
          track(p.key(), () -> gate(p.key()).await());
        }));
  }

  CountDownLatch gate(String key) {
    return gates.computeIfAbsent(key, k -> new CountDownLatch(1));
  }

  void release(String key) {
    gate(key).countDown();
  }

  private void track(String name, Body body) throws Exception {
    started.add(name);
    executions.computeIfAbsent(name, k -> new AtomicInteger()).incrementAndGet();
    int now = concurrent.incrementAndGet();
    maxConcurrent.accumulateAndGet(now, Math::max);
    try {
      body.run();
      finished.add(name);
    } finally {
      concurrent.decrementAndGet();
    }
  }

  interface Body {
    void run() throws Exception;
  }

  interface Fn<P> {
    void run(P payload, TaskContext ctx) throws Exception;
  }

  static <P extends TaskPayload> TaskHandler<P> handler(Class<P> type, Fn<P> fn) {
    return new TaskHandler<>() {
      @Override
      public Class<P> payloadType() {
        return type;
      }

      @Override
      public void execute(P payload, TaskContext context) throws Exception {
        fn.run(payload, context);
      }
    };
  }
}
