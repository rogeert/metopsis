package com.metopsis.cli.client;

/** What was found when the service was to be started. */
public enum StartResult {
    /** It was running already. */
    WAS_RUNNING,
    /** It has been started. */
    STARTED
}
