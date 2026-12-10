---
sidebar_position: 3
title: Persistence with listeners
---

# Persistence with listeners

The engine stores nothing. Your application keeps a history, shows jobs in a UI or feeds metrics by
subscribing a `JobListener`:

```java title="Persistence.java"
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobEvent;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobListener;
import com.metopsis.engine.JobLogLine;
import com.metopsis.engine.Subscription;
import com.metopsis.engine.json.EncodedPayload;
import com.metopsis.engine.json.JsonPayloadCodec;

public class Persistence {

  /** Your storage: a table keyed by job id, upserted with each event. */
  interface JobTable {
    void upsert(String id, String group, String status, long version, String payloadType, String payloadJson, String error);
    void appendLog(String id, String line);
  }

  static Subscription persist(JobEngine engine, JobTable table) {
    JsonPayloadCodec codec = JsonPayloadCodec.withBuiltIns();
    return engine.subscribe(new JobListener() {
      @Override
      public void onEvent(JobEvent event) {
        Job job = event.job();                         // every event carries the whole job
        EncodedPayload payload = codec.encode(job.spec().payload());
        table.upsert(job.id().toString(), job.group().orElse(null), job.status().name(), job.version(),
            payload.type(), payload.json(), job.error().orElse(null));
      }

      @Override
      public void onLog(JobId id, JobLogLine line) {
        table.appendLog(id.toString(), line.message());
      }
    });
  }
}
```

## What a listener can rely on

- **Every event carries the whole `Job`.** A listener doesn't have to merge partial updates: it can simply
  upsert the job by id. Keep `version` and ignore a write whose version is lower than the stored one.
- **Order.** The events of one job arrive in the order the changes happened.
- **Isolation.** Each listener has its own queue and virtual thread, so a slow database delays only its own
  writes, never the jobs or the other listeners. A listener that throws is logged and keeps receiving
  events.
- **Logs.** `onLog(JobId, JobLogLine)` receives each log line of a job (`sequence`, `at`, `attempt`,
  `level`, `logger`, `message`). It has a default empty implementation.
- **Shutdown.** `close()` drains the listeners, so the final `FAILED` events of jobs stopped by the
  shutdown are delivered before it returns.
- **Unsubscribing.** `subscribe` returns a `Subscription`. Call `close()` on it to stop receiving events.

## Storing payloads as JSON

`JsonPayloadCodec.withBuiltIns()` encodes and decodes the built-in payloads, such as `FFmpegTask` and the
HLS steps.

- **Encoding.** `encode(payload)` returns an `EncodedPayload(type, json)`. Store both: the type selects the
  decoder.
- **Decoding.** `decode(new EncodedPayload(type, json))` rebuilds the payload, for instance to resubmit a
  stored job after a restart.
- **Your own task types** need an encoder and a decoder registered (see [Custom tasks](custom-tasks)).

The codec uses SnakeYAML Engine (JSON is YAML 1.2). The engine therefore doesn't drag a Jackson version
into your application.

## After a crash

`close()` was never called after a crash, so your table may still hold jobs as `QUEUED` or `RUNNING`. No
engine will ever finish them. **Mark those jobs failed when your application starts, before it starts a new
engine,** then resubmit what should run again.
