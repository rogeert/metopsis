package com.metopsis.core;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A subtitle stream.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 */
public record SubtitleStream(
        int index,
        Optional<String> codecName,
        Set<Disposition> dispositions,
        Map<String, String> tags,
        Map<String, String> properties)
        implements MediaStream {

    /** The text formats that every FFmpeg can read, by ffprobe's names. */
    private static final Set<String> CONVERTIBLE = Set.of(
            "ass", "eia_608", "jacosub", "microdvd", "mov_text", "mpl2", "pjs", "realtext", "sami", "stl", "subrip",
            "subviewer", "subviewer1", "text", "vplayer", "webvtt");

    /** Copies the collections and checks that nothing is null. */
    public SubtitleStream {
        Objects.requireNonNull(codecName, "codecName");
        dispositions = Set.copyOf(dispositions);
        tags = Ordered.copyOf(tags);
        properties = Ordered.copyOf(properties);
    }

    /** Whether the subtitles are in this format. */
    public boolean hasCodec(SubtitleCodec codec) {
        return codecName.filter(codec.ffprobeName()::equals).isPresent();
    }

    /**
     * Whether FFmpeg can turn the subtitles into another text format. Not if they are pictures, as on discs, or in a
     * format that FFmpeg can't read.
     */
    public boolean isConvertible() {
        return codecName.filter(CONVERTIBLE::contains).isPresent();
    }
}
