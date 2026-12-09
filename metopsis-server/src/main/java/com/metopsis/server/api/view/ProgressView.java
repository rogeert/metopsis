package com.metopsis.server.api.view;

/**
 * Progress of a running job.
 *
 * @param percent 0–100; null when the total is unknown (e.g. live inputs)
 * @param detail human-readable speed, fps and ETA; null if none
 */
public record ProgressView(@Nullable Double percent, @Nullable String detail) {}
