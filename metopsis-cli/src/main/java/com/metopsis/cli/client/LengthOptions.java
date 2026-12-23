package com.metopsis.cli.client;

import com.metopsis.cli.protocol.Settings;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Knows which FFmpeg options make the result shorter or longer than the input. */
public final class LengthOptions {

    private static final Set<String> OPTIONS = Set.of(
            "-t", "-to", "-ss", "-sseof", "-fs", "-shortest", "-frames", "-vframes", "-aframes", "-stream_loop",
            "-itsscale", "-i", "-filter_complex", "-lavfi", "-f", "-bsf", "-filter_script");

    /** Behind these follow filters. */
    private static final Set<String> FILTER_OPTIONS = Set.of("-vf", "-af", "-filter");

    /** Filters that surely keep the length. Any other might change it. */
    private static final Set<String> HARMLESS_FILTERS = Set.of(
            "acompressor", "alimiter", "ass", "bass", "bwdif", "colorspace", "crop", "cropdetect", "deband", "deblock",
            "delogo", "drawbox", "drawtext", "dynaudnorm", "eq", "equalizer", "format", "fps", "hflip", "highpass",
            "hqdn3d", "hue", "loudnorm", "lowpass", "lut3d", "nlmeans", "pad", "pan", "realtime", "scale", "setdar",
            "setsar", "subtitles", "tonemap", "transpose", "treble", "unsharp", "vflip", "volume", "yadif", "zscale");

    private LengthOptions() {}

    /** The length of the result; empty if it can't be told. */
    public static Optional<Duration> lengthOfResult(Settings settings, Optional<Duration> lengthOfInput) {
        return settings instanceof Settings.Options(List<String> arguments) && areIn(arguments)
                ? Optional.empty() : lengthOfInput;
    }

    /** Whether one of these can change the length. If in doubt, yes: no percentage is better than a wrong one. */
    private static boolean areIn(List<String> arguments) {
        for (int i = 0; i < arguments.size(); i++) {
            // Such as "-filter" in "-filter:v:0".
            String option = arguments.get(i).split(":", 2)[0];
            if (OPTIONS.contains(option)) {
                return true;
            }
            if (FILTER_OPTIONS.contains(option) && i + 1 < arguments.size() && !isHarmless(arguments.get(i + 1))) {
                return true;
            }
        }
        return false;
    }

    /** A comma inside a value gives a part that is no filter, and so counts as unknown. */
    private static boolean isHarmless(String filters) {
        return Arrays.stream(filters.split(","))
                .map(filter -> filter.strip().split("[=@]", 2)[0])
                .allMatch(HARMLESS_FILTERS::contains);
    }
}
