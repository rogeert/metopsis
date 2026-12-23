package com.metopsis.core;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/** Picks the streams that a player would play. */
final class MainStreams {

    private MainStreams() {}

    /** The first video that isn't a cover. */
    static Optional<VideoStream> film(MediaInfo info) {
        return info.videoStreams().stream().filter(Predicate.not(VideoStream::isCoverArt)).findFirst();
    }

    /** The first audio track that is marked as default, otherwise the first. */
    static Optional<AudioStream> sound(MediaInfo info) {
        List<AudioStream> tracks = info.audioStreams();
        return tracks.stream().filter(AudioStream::isDefault).findFirst().or(() -> tracks.stream().findFirst());
    }
}
