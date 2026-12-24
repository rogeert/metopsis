package com.metopsis.engine;

/** Which waiting job gets the next turn. Among equals, it is the one that was submitted first. */
public enum JobPriority {
    /** After all others. Waits as long as others keep coming. */
    LOW,
    /** What a job has if nothing is said. */
    NORMAL,
    /** Before all others. */
    HIGH
}
