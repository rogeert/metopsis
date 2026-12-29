package com.metopsis.core;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.regex.Pattern;

/**
 * What a run will write, to tell how far it is.
 *
 * <p>FFmpeg 7 and 8 report the time of the stream that is furthest behind. Subtitles with long pauses hold it back, and
 * then the number of pictures tells more.
 *
 * @param length empty if unknown
 * @param frameRate the pictures per second that are written, if the reported time can't be trusted; otherwise empty
 */
record Expected(Optional<Duration> length, OptionalDouble frameRate) {

    static final Expected NOTHING = new Expected(Optional.empty(), OptionalDouble.empty());

    private static final int FIRST_WITH_LATE_TIME = 7;
    private static final int LAST_WITH_LATE_TIME = 8;

    /** Streams of an input that are subtitles, or can have some because it is the whole input. */
    private static final Pattern SUBTITLES = Pattern.compile("\\d+(:s(:.*)?)?\\??");
    private static final Pattern SETS_SUBTITLE_CODEC = Pattern.compile("-(scodec|(c|codec):s(:.*)?)");

    /** @param ffmpeg empty if it isn't a release */
    static Expected of(FFmpegCommand command, Optional<Version> ffmpeg) {
        return isLate(ffmpeg) && choosesSubtitles(command.arguments()) ? NOTHING
                : new Expected(command.expectedLength(), OptionalDouble.empty());
    }

    static Expected of(HlsPlan plan, Optional<Version> ffmpeg) {
        if (!isLate(ffmpeg) || plan.subtitles().isEmpty()) {
            return new Expected(plan.length(), OptionalDouble.empty());
        }
        OptionalDouble frameRate = plan.pictures().isEmpty() ? OptionalDouble.empty() : plan.frameRate();
        return frameRate.isEmpty() ? NOTHING : new Expected(plan.length(), frameRate);
    }

    private static boolean isLate(Optional<Version> ffmpeg) {
        return ffmpeg.filter(version -> version.major() >= FIRST_WITH_LATE_TIME
                && version.major() <= LAST_WITH_LATE_TIME).isPresent();
    }

    /** Not those that FFmpeg chooses by itself, for example for Matroska: whether there are any isn't known here. */
    private static boolean choosesSubtitles(List<String> arguments) {
        for (int i = 0; i < arguments.size() - 1; i++) {
            String argument = arguments.get(i);
            if (SETS_SUBTITLE_CODEC.matcher(argument).matches()
                    || argument.equals(Flag.MAP.text()) && SUBTITLES.matcher(arguments.get(i + 1)).matches()) {
                return true;
            }
        }
        return false;
    }
}
