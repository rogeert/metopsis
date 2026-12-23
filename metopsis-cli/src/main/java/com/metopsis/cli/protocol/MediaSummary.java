package com.metopsis.cli.protocol;

import java.time.Duration;
import java.util.Optional;

/**
 * What a person wants to know about an input before choosing what to do with it.
 *
 * @param length empty if unknown, such as for a live stream
 * @param picture the moving picture; empty for sound only, even with a cover
 * @param soundTracks how many there are
 * @param unsupportedSubtitles how many subtitle tracks a folder for streaming can't have, such as those made of
 *     pictures
 * @param sizeBytes empty if unknown
 */
public record MediaSummary(
        Optional<Duration> length,
        Optional<Frame> picture,
        int soundTracks,
        int unsupportedSubtitles,
        Optional<Long> sizeBytes) {

    /**
     * The size of the picture.
     *
     * @param hdr whether it has a range of brightness that ordinary screens can't show
     */
    public record Frame(int width, int height, boolean hdr) {}
}
