package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Locations;
import com.metopsis.core.AudioStream;
import com.metopsis.core.MediaInfo;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Tells whether a part of a file can be cut out by copying, before a person chooses that. Core has the last word. */
final class FastCut {

    /** FFmpeg jumps to wrong places in these. */
    private static final Set<String> MPEG = Set.of("mpegts", "mpeg");
    private static final Set<String> FILM_ENDINGS = Set.of(".mp4", ".m4v", ".mov", ".mkv", ".webm");

    /** It can hold almost everything. */
    private static final String ANY_FILM = ".mkv";

    /** By the name that ffprobe gives a codec. A copied part of FLAC would say that it has the old length. */
    private static final Map<String, String> SOUND_ENDINGS =
            Map.of("aac", ".m4a", "mp3", ".mp3", "opus", ".opus", "pcm_s16le", ".wav");

    private FastCut() {}

    /** The ending such a part needs; empty if it isn't possible. */
    static Optional<String> endingFor(String input, MediaInfo media, boolean isFilm) {
        // Nothing would notice a start after the end.
        if (media.duration().isEmpty()) {
            return Optional.empty();
        }
        if (isFilm) {
            return MPEG.contains(media.formatName()) ? Optional.empty() : Optional.of(filmEnding(input));
        }
        Optional<AudioStream> sound = media.audioStreams().stream().filter(AudioStream::isDefault).findFirst()
                .or(() -> media.audioStreams().stream().findFirst());
        return sound.flatMap(AudioStream::codecName).map(SOUND_ENDINGS::get);
    }

    private static String filmEnding(String film) {
        return Locations.endingOf(Locations.nameOf(film))
                .map(ending -> ending.toLowerCase(Locale.ROOT))
                .filter(FILM_ENDINGS::contains)
                .orElse(ANY_FILM);
    }
}
