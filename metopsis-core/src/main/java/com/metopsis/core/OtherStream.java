package com.metopsis.core;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A stream that is neither video, audio nor subtitles, such as an attached font.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 *
 * @param type data or attachment; empty for a type that this version of Metopsis doesn't know
 */
public record OtherStream(
        int index,
        Optional<String> codecName,
        Optional<StreamType> type,
        Set<Disposition> dispositions,
        Map<String, String> tags,
        Map<String, String> properties)
        implements MediaStream {

    /** Copies the collections and checks that nothing is null. */
    public OtherStream {
        Objects.requireNonNull(codecName, "codecName");
        Objects.requireNonNull(type, "type");
        dispositions = Set.copyOf(dispositions);
        tags = Ordered.copyOf(tags);
        properties = Ordered.copyOf(properties);
    }
}
