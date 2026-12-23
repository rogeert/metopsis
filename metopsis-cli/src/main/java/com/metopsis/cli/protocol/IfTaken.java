package com.metopsis.cli.protocol;

/** What to do if the name of an output is already used. */
public enum IfTaken {
    /** Add {@code -2}, {@code -3} and so on to the name. */
    NUMBER,
    /** Don't add the job. */
    REFUSE,
    /** Replace the file. */
    REPLACE
}
