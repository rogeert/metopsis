package com.metopsis.engine;

/** Occupancy of a resource pool. */
public record PoolUsage(String name, int capacity, int inUse) {}
