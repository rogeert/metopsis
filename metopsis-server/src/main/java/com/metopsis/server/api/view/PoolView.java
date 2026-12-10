package com.metopsis.server.api.view;

import java.util.Objects;

/** A resource pool of the server's engine: permits in use out of capacity. */
public record PoolView(String name, int capacity, int inUse) {

  public PoolView {
    Objects.requireNonNull(name, "name");
  }
}
