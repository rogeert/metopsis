package com.metopsis.cli.protocol;

import java.util.Arrays;

/** The exit codes of the service process. They tell the client that started it what happened. */
public enum ServiceExit {
    /** It ended because it was asked to. */
    ENDED(0),
    /** Something unexpected. The log says more. */
    FAILED(1),
    /** Another service runs already. */
    ALREADY_RUNNING(10),
    /** FFmpeg is missing, too old or doesn't work. */
    NO_FFMPEG(11),
    /** It was started with administrator rights or as root. */
    TOO_MANY_RIGHTS(12),
    /** Others can enter its folder. */
    UNSAFE_FOLDER(13),
    /** Its folder can't be written. */
    NO_ACCESS(14),
    /** Its socket can't be made, for example because the path is too long for the system. */
    NO_SOCKET(15),
    /** The saved list of jobs is from a newer version. */
    NEWER_LIST(16),
    /** The saved list of jobs can't be read. */
    UNREADABLE_LIST(17);

    private final int code;

    ServiceExit(int code) {
        this.code = code;
    }

    /** The exit code. */
    public int code() {
        return code;
    }

    /** The meaning of an exit code; {@link #FAILED} for an unknown one. */
    public static ServiceExit of(int code) {
        return Arrays.stream(values()).filter(exit -> exit.code == code).findFirst().orElse(FAILED);
    }
}
