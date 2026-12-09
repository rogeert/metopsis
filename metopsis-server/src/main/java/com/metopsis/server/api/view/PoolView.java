package com.metopsis.server.api.view;

import java.util.Objects;

/** A resource pool on the server's worker: permits in use out of capacity. */
public record PoolView(String name, int capacity, int inUse) {

  public PoolView {
    Objects.requireNonNull(name, "name");
  }
}
