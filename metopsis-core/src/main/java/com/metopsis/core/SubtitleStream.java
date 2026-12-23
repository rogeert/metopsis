package com.metopsis.core;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** A subtitle stream. */
public record SubtitleStream(
        int index,
        Optional<String> codecName,
        Set<Disposition> dispositions,
        Map<String, String> tags,
        Map<String, String> properties)
        implements MediaStream {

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
}
