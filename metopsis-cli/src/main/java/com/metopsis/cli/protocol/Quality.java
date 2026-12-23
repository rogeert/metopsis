package com.metopsis.cli.protocol;

/** How good an encoded picture is, which decides how large the file gets. */
public enum Quality {
    /** Hardly any difference to the original, in a larger file. */
    HIGH,
    /** The usual middle. */
    NORMAL,
    /** A small file, with visible losses. */
    SMALL
}
