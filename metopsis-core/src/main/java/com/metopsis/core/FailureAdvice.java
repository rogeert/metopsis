package com.metopsis.core;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Turns errors that FFmpeg and ffprobe often report into a message that says what to do. */
enum FailureAdvice {
    OUTPUT_EXISTS(
            "File '(?:file:)?(.*)' already exists",
            "FFmpeg refused to replace an existing file: %s",
            "Call overwrite() on the command to replace it, or choose another output."),
    NO_ENCODER(
            "Unknown encoder '(.*)'",
            "This FFmpeg has no encoder called %s.",
            "Choose another codec, or install an FFmpeg that was built with it. \"ffmpeg -encoders\" lists what it"
                    + " has."),
    CARD_BUSY(
            "OpenEncodeSessionEx failed",
            "The graphics card takes no more encodes now. Run fewer at once, close programs that record or stream, or"
                    + " encode on the processor with videoCodec(...)."),
    TOO_SMALL_FOR_CARD(
            "Frame Dimension less than the minimum",
            "The picture is too small for the graphics card. Make it larger, leave out the small sizes of an HLS"
                    + " package, or encode on the processor with videoCodec(...)."),
    /** The first one above also logs this. */
    NOT_ON_THIS_CARD(
            "No capable devices found",
            "The graphics card can't encode this video. For H.264, many allow at most 4096 pixels in width, and only 8"
                    + " bits: call pixelFormat(YUV420P), choose H265, or encode on the processor with videoCodec(...)."),
    NO_STREAM(
            "Stream map '.*' matches no streams",
            "Check with probe(...) what the input has, or use mapIfPresent(...) for streams that may be missing."),
    NO_FORMAT(
            "Unable to choose an output format",
            "Use a usual file extension for the output, such as .mp4, or call container(...)."),
    MISSING(
            "No such file or directory",
            "Check that the file and its folder exist. A relative path starts at the folder the program runs in."),
    NOT_MEDIA("Invalid data found", "The input is damaged, incomplete or not a media file."),
    NO_ACCESS("Permission denied", "Check that it is a file, not a folder, and that this program may use it.");

    /** The last errors tell the most; the rest is in the exception. */
    private static final int SHOWN_ERRORS = 5;

    private static final String LINE_BREAK = "\n";
    private static final String INDENT = "  ";
    private static final String UNKNOWN_FAILURE = "All logged errors and the full command line are in this exception.";

    private final Pattern sign;
    private final Optional<String> summary;
    private final String advice;

    FailureAdvice(String sign, String advice) {
        this(sign, Optional.empty(), advice);
    }

    FailureAdvice(String sign, String summary, String advice) {
        this(sign, Optional.of(summary), advice);
    }

    FailureAdvice(String sign, Optional<String> summary, String advice) {
        this.sign = Pattern.compile(sign);
        this.summary = summary;
        this.advice = advice;
    }

    /**
     * The message for a failure.
     *
     * @param summary what failed, used if the errors don't tell it better
     */
    static String message(String summary, List<String> errors) {
        return Arrays.stream(values())
                .flatMap(known -> known.explain(summary, errors).stream())
                .findFirst()
                .orElseGet(() -> withErrors(summary, errors, UNKNOWN_FAILURE));
    }

    private Optional<String> explain(String general, List<String> errors) {
        return errors.stream()
                .map(sign::matcher)
                .filter(Matcher::find)
                .findFirst()
                .map(match -> summary.map(own -> own.formatted(match.group(1)) + LINE_BREAK + advice)
                        .orElseGet(() -> withErrors(general, errors, advice)));
    }

    static String withErrors(String summary, List<String> errors, String advice) {
        String shown = errors.stream()
                .skip(Math.max(0, errors.size() - SHOWN_ERRORS))
                .map(error -> INDENT + error + LINE_BREAK)
                .collect(Collectors.joining());
        return summary + LINE_BREAK + shown + advice;
    }
}
