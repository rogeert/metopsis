package com.metopsis.engine;

import com.metopsis.core.command.LogLevel;
import java.time.Instant;

/** How one attempt ended, and what that does to the job. */
sealed interface Outcome {

  /** The job after this outcome; {@code running} is the job in its attempt. */
  Job applyTo(Job running, Instant now);

  /** The engine's line in the job's log. */
  String describe(Job running);

  LogLevel level();

  record Success() implements Outcome {
    @Override
    public Job applyTo(Job running, Instant now) {
      return running.succeed(now);
    }

    @Override
    public String describe(Job running) {
      return "succeeded";
    }

    @Override
    public LogLevel level() {
      return LogLevel.INFO;
    }
  }

  /** The task failed or timed out: retried after a backoff while attempts remain. */
  record Failure(String message) implements Outcome {
    @Override
    public Job applyTo(Job running, Instant now) {
      return running.hasAttemptsLeft()
          ? running.retry(now, message, now.plus(running.spec().retry().backoffBefore(running.attempt() + 1)))
          : running.fail(now, message);
    }

    @Override
    public String describe(Job running) {
      return "attempt " + running.attempt() + " failed: " + message;
    }

    @Override
    public LogLevel level() {
      return LogLevel.ERROR;
    }
  }

  record Cancelled() implements Outcome {
    @Override
    public Job applyTo(Job running, Instant now) {
      return running.cancel(now, "cancelled");
    }

    @Override
    public String describe(Job running) {
      return "cancelled";
    }

    @Override
    public LogLevel level() {
      return LogLevel.INFO;
    }
  }

  /** The engine stopped the job while shutting down: failed for good, never retried. */
  record Aborted(String reason) implements Outcome {
    @Override
    public Job applyTo(Job running, Instant now) {
      return running.abort(now, reason);
    }

    @Override
    public String describe(Job running) {
      return reason;
    }

    @Override
    public LogLevel level() {
      return LogLevel.WARNING;
    }
  }
}
