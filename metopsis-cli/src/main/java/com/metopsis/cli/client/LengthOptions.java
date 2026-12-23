package com.metopsis.cli.client;

import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.Settings;
import java.time.Duration;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** Knows how long a result will be, and which FFmpeg options make it shorter or longer than the input. */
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

    /** The length of the result; empty if it can't be told, or for pictures. */
    public static Optional<Duration> lengthOfResult(Settings settings, List<MediaSummary> inputs) {
        Optional<Duration> first = inputs.getFirst().length();
        return switch (settings) {
            case Settings.Options(List<String> arguments) -> areIn(arguments) ? Optional.empty() : first;
            case Settings.OnePicture _, Settings.Pictures _ -> Optional.empty();
            case Settings.Trim(Duration from, Optional<Duration> to, _, _) -> endOf(to, first)
                    .map(end -> end.minus(from))
                    .filter(Duration::isPositive);
            case Settings.Join _ -> inputs.stream()
                    .map(MediaSummary::length)
                    .reduce(Optional.of(Duration.ZERO), (sum, next) -> sum.flatMap(known -> next.map(known::plus)));
            case Settings.Codecs _, Settings.Streaming _, Settings.Audio _ -> first;
        };
    }

    /** The wanted end or that of the film, whichever comes first. */
    private static Optional<Duration> endOf(Optional<Duration> wanted, Optional<Duration> length) {
        return Stream.concat(wanted.stream(), length.stream()).min(Comparator.naturalOrder());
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
