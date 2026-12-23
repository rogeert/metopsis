package com.metopsis.cli.protocol;

/** What encodes the picture. */
public enum EncodeOn {
    /** Usually gives the smaller file. */
    PROCESSOR,
    /** Much faster, but not every computer has one that can. Then the job is refused. */
    GRAPHICS_CARD
}
