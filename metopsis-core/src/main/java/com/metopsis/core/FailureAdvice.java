package com.metopsis.core;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
    /** Other reasons, such as "unsupported device", don't pass by waiting. */
    CARD_BUSY(
            "OpenEncodeSessionEx failed: (?:incompatible client key|out of memory)",
            "The graphics card takes no more encodes now. Run fewer at once, close programs that record or stream, or"
                    + " encode on the processor with videoCodec(...)."),
    TOO_SMALL_FOR_CARD(
            "less than the minimum supported value",
            "The picture is too small for the graphics card. Make it larger, leave out the small sizes of an HLS"
                    + " package, or encode on the processor with videoCodec(...)."),
    /** The first one above also logs this. */
    NOT_ON_THIS_CARD(
            "No capable devices found",
            "The graphics card can't encode this video. For H.264, many allow at most 4096 pixels in width, and only 8"
                    + " bits: call pixelFormat(YUV420P), choose H265, or encode on the processor with"
                    + " videoCodec(...)."),
    NO_COLOUR_CONVERSION(
            "No such filter: '(zscale|tonemap)'",
            "This FFmpeg can't convert the colours of HDR films: it has no filter called %s.",
            "Install an FFmpeg that was built with zimg, such as a \"full\" build."),
    NO_STREAM(
            "Stream map '.*' matches no streams",
            "Check with probe(...) what the input has, or use mapIfPresent(...) for streams that may be missing."),
    NO_FORMAT(
            "Unable to choose an output format",
            "Use a usual file extension for the output, such as .mp4, or call container(...)."),
    NUMBERED_PICTURES(
            "Could find no file with path '(?:file:)?(.*)' and index",
            "FFmpeg takes the name of this picture for a numbered series: %s",
            "For a single picture, rename the file so that there is no % in its name."),
    MISSING(
            "No such file or directory",
            "Check that the file and its folder exist. A relative path starts at the folder the program runs in."),
    NOT_MEDIA("Invalid data found", "The input is damaged, incomplete or not a media file."),
    NO_ACCESS("Permission denied", "Check that it is a file, not a folder, and that this program may use it."),
    /** Also logs the sign of the next one. */
    ENCODER_REFUSED(
            "Generic error in an external library",
            "The encoder can't work with these settings. The errors before it say why, such as an odd width or"
                    + " height."),
    /** Other failures end with this too, but there it is left out as a consequence. */
    NOTHING_THERE(
            "Empty output stream|Output file is empty|Nothing was written into output file",
            "Nothing is there at the wanted time. Choose an earlier one.");

    /** The last errors tell the most; the rest is in the exception. */
    private static final int SHOWN_ERRORS = 5;

    /** What FFmpeg logs after a cause, so that it tells nothing unless it is all there is. */
    private static final Pattern CONSEQUENCE = Pattern.compile("Error while opening encoder - maybe incorrect"
            + " parameters|Could not open encoder before EOF|Error sending frames to consumers|Error while"
            + " filtering|Task finished with error|Terminating thread with (error|return code)|Nothing was written into"
            + " output file"
            // FFmpeg 9.1, if a JPEG file got no picture that says which colors it has.
            + "|Non full-range YUV is non-standard");

    private static final String NO_CARD =
            "Metopsis can use NVIDIA and AMD cards, and Apple chips. Update the driver, or use"
                    + " graphicsCardOrProcessor(...).";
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
    static String message(String summary, List<String> logged) {
        List<String> errors = causes(logged);
        return Arrays.stream(values())
                .flatMap(known -> known.explain(summary, errors).stream())
                .findFirst()
                .orElseGet(() -> withErrors(summary, errors, firstOfLast(errors), UNKNOWN_FAILURE));
    }

    /** The message if no graphics card could encode a picture that every card can. */
    static String messageOfTrial(VideoCodec codec, List<String> logged) {
        List<String> errors = causes(logged);
        String general = "No graphics card can encode " + codec + " now.";
        return Stream.of(NO_ENCODER, CARD_BUSY)
                .flatMap(known -> known.explain(general, errors).stream())
                .findFirst()
                // The first error is the cause here, and the others follow from it.
                .orElseGet(() -> withErrors(general, errors, 0, NO_CARD));
    }

    /** All of them, if none is a cause. */
    private static List<String> causes(List<String> errors) {
        List<String> causes = errors.stream().filter(error -> !CONSEQUENCE.matcher(error).find()).toList();
        return causes.isEmpty() ? errors : causes;
    }

    private Optional<String> explain(String general, List<String> errors) {
        for (int i = 0; i < errors.size(); i++) {
            Matcher match = sign.matcher(errors.get(i));
            if (match.find()) {
                int found = i;
                return Optional.of(summary.map(own -> own.formatted(match.group(1)) + LINE_BREAK + advice)
                        .orElseGet(() -> withErrors(
                                general, errors, Math.min(found, firstOfLast(errors)), advice)));
            }
        }
        return Optional.empty();
    }

    private static int firstOfLast(List<String> errors) {
        return Math.max(0, errors.size() - SHOWN_ERRORS);
    }

    private static String withErrors(String summary, List<String> errors, int first, String advice) {
        String shown = errors.stream()
                .skip(first)
                .limit(SHOWN_ERRORS)
                .map(error -> INDENT + error + LINE_BREAK)
                .collect(Collectors.joining());
        return summary + LINE_BREAK + shown + advice;
    }
}
