package com.metopsis.core;

import java.util.Arrays;
import java.util.List;

/** What to do about errors that FFmpeg and ffprobe often report. */
enum FailureAdvice {
    MISSING("No such file or directory", "Check the path. A relative path starts at the folder the program runs in."),
    NOT_MEDIA("Invalid data found", "The file is damaged, incomplete or not a media file."),
    NO_ACCESS("Permission denied", "Check that it is a file, not a folder, and that this program may use it.");

    private static final String UNKNOWN = "The errors and the full command line are in this exception.";

    private final String sign;
    private final String advice;

    FailureAdvice(String sign, String advice) {
        this.sign = sign;
        this.advice = advice;
    }

    /** The advice for the first of these errors that is known. */
    static String forErrors(List<String> errors) {
        return errors.stream()
                .flatMap(error -> Arrays.stream(values()).filter(known -> error.contains(known.sign)))
                .findFirst()
                .map(known -> known.advice)
                .orElse(UNKNOWN);
    }
}
