package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.engine.JobFailure;
import com.metopsis.engine.JobSnapshot;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Says in one line, for people who don't know FFmpeg, why a job failed. */
enum FailureReason {
    DISK_FULL("No space left on device", "The disk is full"),
    /** Other reasons, such as "unsupported device", don't pass by waiting. */
    CARD_BUSY(
            "OpenEncodeSessionEx failed: (?:incompatible client key|out of memory)",
            "The graphics card is busy. Try again later, or on the processor"),
    TOO_SMALL_FOR_CARD(
            "less than the minimum supported value",
            "The picture is too small for the graphics card. Use the processor"),
    /** The first one of the card also logs this. */
    NOT_ON_THIS_CARD("No capable devices found", "The graphics card can't encode this film. Use the processor"),
    EXISTS("already exists", "A file with this name exists"),
    NO_ACCESS("Permission denied", "The file can't be opened or written"),
    MISSING("No such file or directory", "The file or its folder is gone"),
    NOT_MEDIA("Invalid data found", "The input is damaged or not a media file"),
    NO_ENCODER("Unknown encoder", "This FFmpeg lacks a codec for it"),
    NO_STREAM("does not contain any stream", "The input has nothing for this file"),
    WRONG_ENDING("Unable to choose an output format", "The ending of the new file isn't known"),
    NOT_FOR_FORMAT("incorrect codec parameters", "This kind of file can't hold that content"),
    OTHER_FILES("isn't part of an HLS package", "Its folder has other files in it and was left alone"),
    NOT_EMPTY("isn't empty", "A folder with this name exists"),
    BUSY("Another run is writing", "Another program is writing to this folder"),
    STILL_WRITING("its FFmpeg is still writing", "An earlier job for this folder hasn't ended yet"),
    /** Also logs the sign of the next one. */
    ENCODER_REFUSED(
            "Generic error in an external library", "The encoder can't work with this film"),
    NOTHING_THERE("received no packets", "Nothing was found to write. The time may be too late"),
    NO_PICTURE("gave no picture", "The film gave no picture"),
    NO_PLAYLISTS("playlists couldn't be written", "Its last files couldn't be written. The disk may be full"),
    FILE_IN_THE_WAY("is a file, but the package needs", "A file with this name is in the way"),
    NO_FOLDER_AROUND("the one around it is missing", "The folder around it is gone"),
    FOLDER_REFUSED("can't be used: ", "The folder can't be used. Something in it may be open");

    private static final String UNKNOWN = "FFmpeg gave no reason";
    static final String NOT_BY_FFMPEG = "It failed for a reason that only the log of the service has";

    static final String CHANGED_MEANWHILE = "A file with this name was made, changed or deleted meanwhile";

    private final Pattern sign;
    private final String text;

    FailureReason(String sign, String text) {
        this.sign = Pattern.compile(sign);
        this.text = text;
    }

    boolean isIn(List<String> errors) {
        return errors.stream().anyMatch(error -> sign.matcher(error).find());
    }

    /** Why a job couldn't be started when its turn came. */
    static String of(Answer.Refused refused) {
        return switch (refused.reason()) {
            case NO_GRAPHICS_CARD -> "No NVIDIA card can encode this now. Use the processor";
            case NO_CARD_IN_FFMPEG -> "This FFmpeg can't use graphics cards. Use the processor";
            case GRAPHICS_CARD_BUSY -> CARD_BUSY.text;
            case UNREADABLE_INPUT -> "FFmpeg can't read the input: " + refused.detail();
            case INVALID, UNKNOWN_ADDRESS -> "This can't be used: " + refused.detail();
            default -> NOT_BY_FFMPEG;
        };
    }

    static String of(JobSnapshot job) {
        List<String> errors = job.errors();
        // Without an exit code, FFmpeg didn't end the job, so only the message says why.
        List<String> signs = Stream.concat(
                        errors.stream(),
                        job.failure().filter(failure -> failure.exitCode().isEmpty()).map(JobFailure::message).stream())
                .toList();
        for (FailureReason reason : values()) {
            if (reason.isIn(signs)) {
                return reason.text;
            }
        }
        if (!errors.isEmpty()) {
            return errors.getLast();
        }
        return job.failure().filter(failure -> failure.exitCode().isEmpty()).isPresent() ? NOT_BY_FFMPEG : UNKNOWN;
    }
}
