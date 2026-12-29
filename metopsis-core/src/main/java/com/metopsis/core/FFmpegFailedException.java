package com.metopsis.core;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/** FFmpeg or ffprobe ran, but failed. */
public final class FFmpegFailedException extends FFmpegException {

    private static final long serialVersionUID = 1L;

    // Types that can be serialized, as Java expects of every exception.
    private final Integer exitCode;
    private final ArrayList<String> errors;
    private final ArrayList<String> commandLine;
    private final boolean stoppedBySignal;

    FFmpegFailedException(String message, OptionalInt exitCode, List<String> errors, List<String> commandLine) {
        this(message, exitCode, errors, commandLine, null);
    }

    /** For FFmpeg that somebody else stopped. */
    static FFmpegFailedException afterSignal(
            String message, OptionalInt exitCode, List<String> errors, List<String> commandLine) {
        return new FFmpegFailedException(message, exitCode, errors, commandLine, null, true);
    }

    FFmpegFailedException(
            String message, OptionalInt exitCode, List<String> errors, List<String> commandLine, Throwable cause) {
        this(message, exitCode, errors, commandLine, cause, false);
    }

    private FFmpegFailedException(
            String message, OptionalInt exitCode, List<String> errors, List<String> commandLine, Throwable cause,
            boolean stoppedBySignal) {
        super(message, cause);
        this.stoppedBySignal = stoppedBySignal;
        this.exitCode = exitCode.isPresent() ? exitCode.getAsInt() : null;
        this.errors = new ArrayList<>(errors);
        this.commandLine = new ArrayList<>(Secrets.hideInCommandLine(commandLine));
    }

    /** The exit code, or empty if Metopsis had to stop the process or something else than FFmpeg failed. */
    public OptionalInt exitCode() {
        return exitCode == null ? OptionalInt.empty() : OptionalInt.of(exitCode);
    }

    /**
     * Whether a signal from outside this program ended FFmpeg, such as Ctrl+C or the shutdown of the system. FFmpeg
     * then finishes its files, so they are kept even with {@link FFmpegTask#deleteOutputOnFailure()}.
     */
    public boolean stoppedBySignal() {
        return stoppedBySignal;
    }

    /** The last lines that were logged as errors, oldest first. */
    public List<String> errors() {
        return List.copyOf(errors);
    }

    /**
     * The executable and all its arguments. Secrets are hidden as in {@link RunLog}, also in the message and in {@link
     * #errors()}. Not every secret is recognized, such as a stream key in a path, so look at it before you publish it.
     * {@link FFmpegTask#arguments()} has the exact arguments.
     */
    public List<String> commandLine() {
        return List.copyOf(commandLine);
    }
}
