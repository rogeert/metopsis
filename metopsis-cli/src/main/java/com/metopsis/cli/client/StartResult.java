package com.metopsis.cli.client;

/** What was found when the service was to be started. */
public enum StartResult {
    /** It was running already. */
    WAS_RUNNING,
    /** It has been started. */
    STARTED,
    /** It has been started, and the last one had ended without being asked to. */
    STARTED_AFTER_CRASH
}
