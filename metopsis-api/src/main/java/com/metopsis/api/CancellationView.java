package com.metopsis.api;

/** Result of a group cancel: how many unfinished jobs were cancelled or flagged. */
public record CancellationView(int cancelled) {}
