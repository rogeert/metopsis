package com.metopsis.cli.service;

import com.metopsis.engine.JobSnapshot;
import java.util.List;

/** Says in one line, for people who don't know FFmpeg, why a job failed. */
enum FailureReason {
    DISK_FULL("No space left on device", "The disk is full"),
    EXISTS("already exists", "A file with this name exists"),
    NO_ACCESS("Permission denied", "The file can't be opened or written"),
    MISSING("No such file or directory", "The file or its folder is gone"),
    NOT_MEDIA("Invalid data found", "The input is damaged or not a media file"),
    NO_ENCODER("Unknown encoder", "This FFmpeg lacks a codec for it"),
    NO_STREAM("does not contain any stream", "The input has nothing for this file"),
    WRONG_ENDING("Unable to choose an output format", "The ending of the new file isn't known"),
    NOT_FOR_FORMAT("incorrect codec parameters", "This kind of file can't hold that content");

    private static final String UNKNOWN = "FFmpeg gave no reason";

    private final String sign;
    private final String text;

    FailureReason(String sign, String text) {
        this.sign = sign;
        this.text = text;
    }

    static String of(JobSnapshot job) {
        List<String> errors = job.errors();
        for (FailureReason reason : values()) {
            if (errors.stream().anyMatch(error -> error.contains(reason.sign))) {
                return reason.text;
            }
        }
        return errors.isEmpty() ? UNKNOWN : errors.getLast();
    }
}
