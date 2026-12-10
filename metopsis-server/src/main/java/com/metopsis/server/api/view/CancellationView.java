package com.metopsis.server.api.view;

/** Result of a group cancel: how many unfinished jobs were cancelled or flagged. */
public record CancellationView(int cancelled) {}
