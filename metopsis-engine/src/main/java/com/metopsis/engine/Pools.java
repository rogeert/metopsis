package com.metopsis.engine;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Semaphore;

/**
 * Permits per resource pool. Only the dispatcher acquires, so "has room" stays true until it
 * acquires; runners release.
 */
final class Pools {

  private final Map<String, Semaphore> permits = new TreeMap<>();
  private final Map<String, Integer> capacity;

  Pools(Map<String, Integer> capacity) {
    this.capacity = Map.copyOf(capacity);
    capacity.forEach((name, n) -> permits.put(name, new Semaphore(n)));
  }

  boolean exists(String pool) {
    return permits.containsKey(pool);
  }

  Set<String> names() {
    return permits.keySet();
  }

  boolean hasRoom(String pool) {
    return permits.get(pool).availablePermits() > 0;
  }

  /** Takes a permit the caller just saw free with {@link #hasRoom}. */
  void acquire(String pool) {
    if (!permits.get(pool).tryAcquire()) {
      throw new IllegalStateException("No permit left in pool " + pool);
    }
  }

  void release(String pool) {
    permits.get(pool).release();
  }

  List<PoolUsage> usage() {
    return permits.entrySet().stream()
        .map(e -> new PoolUsage(e.getKey(), capacity.get(e.getKey()), capacity.get(e.getKey()) - e.getValue().availablePermits()))
        .sorted(Comparator.comparing(PoolUsage::name))
        .toList();
  }
}
