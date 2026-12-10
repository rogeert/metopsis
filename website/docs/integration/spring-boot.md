---
sidebar_position: 1
title: Spring Boot
---

# Spring Boot

The engine is a plain object with a `close()` method, so wiring it into Spring is a handful of beans.
Metopsis's own server does it this way (`EngineConfiguration`):

```java title="MediaConfiguration.java"
@Configuration(proxyBeanMethods = false)
public class MediaConfiguration {

  @Bean
  public FFmpegBinary ffmpegBinary(@Value("${media.ffmpeg-home:}") String home) {
    // fail the context on a missing FFmpeg: a service that cannot run it would accept jobs only to fail them
    FFmpegBinary binary = home.isBlank() ? FFmpegBinary.locate() : FFmpegBinary.inDirectory(Path.of(home));
    return binary.requireVersion(FFmpegBinary.MINIMUM_SUPPORTED);
  }

  @Bean
  public FFmpeg ffmpeg(FFmpegBinary binary) {
    return FFmpeg.of(binary);
  }

  @Bean
  public FFprobe ffprobe(FFmpegBinary binary) {
    return FFprobe.of(binary);
  }

  @Bean
  public TaskRegistry taskRegistry(FFmpeg ffmpeg, PublishHandler publish) {
    return TaskRegistry.withBuiltIns(ffmpeg).register(publish);
  }

  @Bean
  public JsonPayloadCodec payloadCodec() {
    return JsonPayloadCodec.withBuiltIns();
  }

  /** Closed with the context: running jobs get the grace period, the rest are failed and reported. */
  @Bean(destroyMethod = "close")
  public JobEngine jobEngine(TaskRegistry tasks) {
    return JobEngine.builder()
        .tasks(tasks)
        .pool("cpu", 1)
        .pool("nvenc", 3)
        .shutdownGrace(Duration.ofSeconds(30))
        .build();
  }
}
```

## Persisting jobs

Subscribe the listener once the engine exists, and mark stale jobs failed **before** it does. A component
that depends on the engine works:

```java
@Component
public class JobHistory implements JobListener {

  private final JobRepository repository;
  private final JsonPayloadCodec codec;

  public JobHistory(JobRepository repository, JsonPayloadCodec codec, JobEngine engine) {
    this.repository = repository;
    this.codec = codec;
    // jobs a crashed process left behind can never finish now
    repository.failUnfinished("the application stopped before the job finished");
    engine.subscribe(this);   // never closed: the engine drains its listeners when it closes
  }

  @Override
  public void onEvent(JobEvent event) {
    Job job = event.job();
    EncodedPayload payload = codec.encode(job.spec().payload());
    repository.upsertIfNewer(job.id().toString(), job.version(), job.status().name(), payload.type(), payload.json());
  }
}
```

Don't unsubscribe when the context shuts down. Spring destroys `JobHistory` before the engine it depends
on, so an unsubscribe there would lose the final `FAILED` events that `close()` publishes for the jobs it
stops. Left subscribed, the listener receives them, because `close()` drains its listeners before it
returns. The repository it writes to must still be usable at that point, so it should not be closed before
the engine is.

## Exposing jobs over HTTP

- **Reading.** `engine.query(JobQuery…)`, `engine.find(id)` and `engine.log(id, after)` back the REST reads.
  Each returns snapshots, so they are safe to serialize.
- **Live updates.** Use a listener that forwards events to Server-Sent Events. Send `job.version()` as the
  event id: a client then ignores a snapshot older than the one it holds.
- **Payloads in responses.** Render them with `JsonPayloadCodec`, so stored jobs and live jobs look the
  same.
- **Job files.** Call `JobFileCompiler` in the request, and return `JobFileException.problems()` as a 400
  with the path of each problem. A UI can then show each error at its field.

## Health

A health indicator can report:

- whether `binary.version()` meets `FFmpegBinary.MINIMUM_SUPPORTED`;
- whether `engine.isRunning()`;
- the pool usage from `engine.pools()`.
