package com.metopsis.cli.protocol;

/** How a part is cut out. */
public enum Cut {
    /** Encoded again, so it starts exactly where it should. */
    EXACT,
    /** Copied: very fast and without loss, but it can start a few seconds earlier. */
    FAST
}
