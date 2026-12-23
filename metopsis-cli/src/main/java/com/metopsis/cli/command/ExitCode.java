package com.metopsis.cli.command;

import com.metopsis.cli.client.Problem;

/** How the program ends. Scripts rely on these numbers. */
enum ExitCode {
    DONE(0),
    FAILED(1),
    /** The command was typed wrongly. Picocli uses the same number. */
    WRONG_USAGE(2),
    NOT_RUNNING(3),
    NO_FFMPEG(4),
    OTHER_VERSION(5);

    private final int number;

    ExitCode(int number) {
        this.number = number;
    }

    int number() {
        return number;
    }

    static ExitCode of(Problem problem) {
        return switch (problem) {
            case NOT_RUNNING -> NOT_RUNNING;
            case NO_FFMPEG -> NO_FFMPEG;
            case OTHER_VERSION -> OTHER_VERSION;
            case NO_ANSWER, TOO_SLOW, REFUSED, TOO_MANY_RIGHTS, UNSAFE_FOLDER, NO_ACCESS, NOT_STARTED -> FAILED;
        };
    }
}
