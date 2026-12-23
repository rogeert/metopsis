package com.metopsis.cli.protocol;

/** What happens to the picture. */
public enum Picture {
    /** Plays almost everywhere. */
    H264,
    /** Smaller files, but slower to make, and older players can't show it. */
    H265,
    /** Taken over unchanged. */
    COPY,
    /** Left out. */
    NONE
}
