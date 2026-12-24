# Public API: metopsis-engine

All in `com.metopsis.engine`. `FFmpeg`, `FFmpegTask` (a command or an HLS package) and `Progress` are from core. Null arguments throw `NullPointerException`.

```java
public final class JobEngine implements AutoCloseable {
    static JobEngine create(FFmpeg ffmpeg);                          // with EngineSettings.defaults()
    static JobEngine create(FFmpeg ffmpeg, EngineSettings settings);

    Job submit(String name, FFmpegTask task);                        // IllegalStateException if closed, IllegalArgumentException for a blank name
    Job submit(JobRequest request);                                  // also IllegalArgumentException if the key is in use
    List<JobSnapshot> snapshots();                                   // in the order of submission
    Optional<Job> find(JobId id);                                    // empty if unknown or dropped
    Optional<Job> find(JobKey key);                                  // the newest with this key
    void stopAll();                                                  // does not wait for the end
    void addListener(JobListener listener);                          // IllegalArgumentException if already added, IllegalStateException if closed
    void removeListener(JobListener listener);                       // IllegalArgumentException if never added
    void close();                                                    // IllegalStateException in a source of this engine
}

public final class JobRequest {                                      // immutable
    static JobRequest of(String name, FFmpegTask task);              // IllegalArgumentException for a blank name
    static JobRequest of(String name, TaskSource source);
    JobRequest withKey(JobKey key);
    JobRequest withPriority(JobPriority priority);                   // NORMAL without this
    JobRequest withRetries(int retries, Duration pause);             // neither negative; no retries without this
    JobRequest withDependencies(Job... jobs);                        // all must complete first; replaces earlier ones
    JobRequest withDependencies(Collection<Job> jobs);
    JobRequest withTimeLimit(Duration limit);                        // above zero; none without this
}

public enum JobPriority { LOW, NORMAL, HIGH }

@FunctionalInterface
public interface TaskSource {
    FFmpegTask prepare() throws Exception;                           // CancellationException withdraws the job
}

public record JobKey(String value) {                                 // not blank
    String toString();                                               // only the value
}

public final class Job {
    JobId id();
    JobSnapshot snapshot();
    JobSnapshot await() throws InterruptedException;                 // the last snapshot, for every ending; IllegalStateException in its own source
    Optional<JobSnapshot> await(Duration limit) throws InterruptedException;  // empty if the job hasn't ended by then
    void stop();                                                     // does not wait for the end
    List<JobAttempt> attempts();                                     // the last 5, with their logs; the last may still go on
}

public record JobId(long value) {                                    // at least 1
    String toString();                                               // only the number
}

public enum JobState {
    QUEUED, RUNNING, STOPPING, COMPLETED, STOPPED, ABORTED, CANCELLED, FAILED;
    boolean isFinished();
}

public record JobAttempt(int number, Optional<RunLog> log, Optional<JobFailure> failure) {}   // RunLog: see 001-run-ffmpeg

public enum StopReason { REQUESTED, TIME_LIMIT, ENGINE_CLOSED, WITHDRAWN, DEPENDENCY }

public record JobDependency(JobId id, String name, Optional<JobKey> key, Optional<JobState> end) {}

public record JobSnapshot(
        JobId id,
        String name,
        Optional<JobKey> key,
        JobState state,
        Optional<StopReason> stopReason,
        List<JobDependency> dependencies,
        int failedAttempts,
        Optional<Progress> progress,
        Instant submittedAt,
        Optional<Instant> startedAt,
        Optional<Instant> finishedAt,
        Optional<JobFailure> failure,
        List<String> errors) {
    Optional<JobDependency> brokenDependency();                      // present exactly if the reason is DEPENDENCY
}

public record JobFailure(String message, OptionalInt exitCode) {     // no exit code if FFmpeg never ran or its code is unknown
}

public record EngineSettings(int maxRunning, int keptFinished) {     // at least 1, at least 0
    static EngineSettings defaults();                                // 2 and 100
    EngineSettings withMaxRunning(int maxRunning);
    EngineSettings withKeptFinished(int keptFinished);
}

@FunctionalInterface
public interface JobListener {
    void changed(JobSnapshot job);
}
```

A record checks its own rules: a `JobSnapshot` has a failure exactly when it is `FAILED` or waits for another attempt, at least one failed attempt when it is `FAILED`, a stop reason exactly when it is `STOPPING`, `STOPPED`, `ABORTED` or `CANCELLED`, a start time unless it never ran, and an end time exactly when it is finished.
