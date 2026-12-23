package com.metopsis.cli.client;

/** Why the service couldn't be asked. */
public enum Problem {
    /** No service runs. */
    NOT_RUNNING,
    /** It runs, but doesn't answer in time. */
    NO_ANSWER,
    /** It answers others, but not this request in time, because a disk or network folder doesn't answer. */
    TOO_SLOW,
    /** It is another version of the program. */
    OTHER_VERSION,
    /** It didn't do what was asked. */
    REFUSED,
    /** FFmpeg is missing, too old or doesn't work. */
    NO_FFMPEG,
    /** The program has administrator rights, which the service must not have. */
    TOO_MANY_RIGHTS,
    /** Others can enter the folder of the service. */
    UNSAFE_FOLDER,
    /** The folder of the service can't be written. */
    NO_ACCESS,
    /** It didn't start for another reason. */
    NOT_STARTED
}
