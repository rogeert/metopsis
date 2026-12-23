package com.metopsis.cli.protocol;

/** What happens to the sound. */
public enum Sound {
    /** Plays almost everywhere. */
    AAC,
    /** Good at small sizes, for newer players. */
    OPUS,
    /** Nothing is lost, for larger files. */
    FLAC,
    /** Taken over unchanged. */
    COPY,
    /** Left out. */
    NONE
}
