package com.metopsis.cli.protocol;

import java.time.Instant;

/**
 * The first thing the service says on each connection. Its components never change, so that versions recognise each
 * other.
 *
 * @param version the version of the program and its messages
 * @param run different for every run of the service, so that its job numbers aren't mistaken for those of another
 * @param process the number of its process
 */
public record Greeting(String version, String run, long process, Instant startedAt) {}
