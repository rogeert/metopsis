package com.metopsis.core;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * One stream of a media file.
 *
 * <p>There will be no other kinds: {@link OtherStream} stands for the rest. A minor version may add components to the
 * records, so their constructors and record patterns can change; the accessors stay.
 */
public sealed interface MediaStream permits VideoStream, AudioStream, SubtitleStream, OtherStream {

    /** The position of the stream in the file, counted from 0 over all types. */
    int index();

    /** FFmpeg's name for the codec, such as {@code h264}. */
    Optional<String> codecName();

    /** What the stream is marked as. Marks that Metopsis doesn't know are left out. */
    Set<Disposition> dispositions();

    /** The tags of the stream, by the names in the file. */
    Map<String, String> tags();

    /** Everything else ffprobe says about the stream, by ffprobe's names, such as {@code profile}. */
    Map<String, String> properties();

    /** The language as the file states it, usually a code such as {@code eng}; empty if undefined. */
    default Optional<String> language() {
        return Tags.language(tags());
    }

    /** Whether players choose this stream unless the viewer picks another. */
    default boolean isDefault() {
        return dispositions().contains(Disposition.DEFAULT);
    }
}
