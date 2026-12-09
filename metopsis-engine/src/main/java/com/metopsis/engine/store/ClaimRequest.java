package com.metopsis.engine.store;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/**
 * A worker asking for work.
 *
 * @param pools pools in which the worker currently has a free permit
 * @param lease how long the claim is valid without renewal
 * @param agingStep a queued job gains one priority point per step waited
 */
public record ClaimRequest(String workerId, Set<String> pools, Instant now, Duration lease, Duration agingStep) {

  public ClaimRequest {
    Objects.requireNonNull(workerId);
    pools = Set.copyOf(pools);
    Objects.requireNonNull(now);
    Objects.requireNonNull(lease);
    Objects.requireNonNull(agingStep);
  }
}
