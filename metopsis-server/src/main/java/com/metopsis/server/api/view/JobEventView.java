package com.metopsis.server.api.view;

import java.time.Instant;
import java.util.Objects;

/**
 * A job state change, as sent on the event stream. The SSE event name is {@code type}; the SSE id
 * is {@code <server instance>-<sequence>}, which clients send back as {@code Last-Event-ID} to
 * resume.
 *
 * @param type {@code job-submitted}, {@code job-queued}, {@code job-started}, {@code
 *     job-progress}, {@code job-retrying}, {@code job-succeeded}, {@code job-failed}, {@code
 *     job-cancelled} or {@code job-skipped}
 * @param job the snapshot after the change
 */
public record JobEventView(long sequence, String type, Instant at, JobView job) {

  public JobEventView {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(job, "job");
  }
}
