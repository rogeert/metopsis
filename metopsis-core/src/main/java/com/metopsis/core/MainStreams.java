package com.metopsis.core;

import java.util.List;
import java.util.Optional;

/** Picks the streams that a player would play. */
final class MainStreams {

    private MainStreams() {}

    /** The first audio track that is marked as default, otherwise the first. */
    static Optional<AudioStream> sound(MediaInfo film) {
        List<AudioStream> tracks = film.audioStreams();
        return tracks.stream().filter(AudioStream::isDefault).findFirst().or(() -> tracks.stream().findFirst());
    }
}
