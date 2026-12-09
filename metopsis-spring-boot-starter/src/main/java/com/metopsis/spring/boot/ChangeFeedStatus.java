package com.metopsis.spring.boot;

import java.time.Instant;
import java.util.Optional;

/**
 * Whether the job store's change feed (how this node learns of other workers' changes) is alive.
 * Defined by stores that have one; the health indicator reports it.
 */
@FunctionalInterface
public interface ChangeFeedStatus {

  /** Since when no feed connection exists; empty while connected. */
  Optional<Instant> disconnectedSince();
}
