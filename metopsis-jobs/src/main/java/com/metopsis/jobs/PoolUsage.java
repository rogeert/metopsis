package com.metopsis.jobs;

/** Occupancy of a resource pool on this worker. */
public record PoolUsage(String name, int capacity, int inUse) {}
