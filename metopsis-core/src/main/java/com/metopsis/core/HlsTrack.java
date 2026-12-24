package com.metopsis.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * An audio or subtitle track of an HLS package, as players show it.
 *
 * @param stream where it comes from
 * @param folder where it goes, relative to the package
 * @param name unique among the tracks of its type
 * @param isDefault whether players choose it unless the viewer picks another
 */
record HlsTrack<S extends MediaStream>(
        S stream, String folder, String name, Optional<LanguageCode> language, boolean isDefault) {

    /**
     * Describes the tracks of one type.
     *
     * @param folders where each goes
     * @param unnamed what to call a track without title and language, such as {@code Audio}
     * @param standard the one that players choose; empty for none
     */
    static <S extends MediaStream> List<HlsTrack<S>> of(
            List<S> streams, Map<S, String> folders, String unnamed, Optional<S> standard) {
        Set<String> taken = new HashSet<>();
        List<HlsTrack<S>> tracks = new ArrayList<>();
        for (S stream : streams) {
            Optional<LanguageCode> language = stream.language().flatMap(LanguageCode::of);
            String name = Tags.title(stream.tags()).map(HlsTrack::withoutQuotes)
                    .filter(title -> !title.isEmpty())
                    .or(() -> language.map(LanguageCode::englishName))
                    .orElse(unnamed + " " + (tracks.size() + 1));
            tracks.add(new HlsTrack<>(
                    stream, folders.get(stream), unique(name, taken), language,
                    standard.filter(stream::equals).isPresent()));
        }
        return List.copyOf(tracks);
    }

    /** The one that the film marks as default, or else the first. */
    static <S extends MediaStream> Optional<S> markedOrFirst(List<S> streams) {
        return streams.stream().filter(MediaStream::isDefault).findFirst().or(() -> streams.stream().findFirst());
    }

    /** The same tracks, with the first as the default if there is none. */
    static <S extends MediaStream> List<HlsTrack<S>> withDefault(List<HlsTrack<S>> tracks) {
        if (tracks.isEmpty() || tracks.stream().anyMatch(HlsTrack::isDefault)) {
            return tracks;
        }
        HlsTrack<S> first = tracks.getFirst();
        List<HlsTrack<S>> changed = new ArrayList<>(tracks);
        changed.set(0, new HlsTrack<>(first.stream, first.folder, first.name, first.language, true));
        return List.copyOf(changed);
    }

    /** A playlist can't have {@code "} or line breaks inside a name. */
    private static String withoutQuotes(String title) {
        return title.replace('"', '\'').replaceAll("\\p{Cntrl}+", " ").strip();
    }

    /** The name, with a number behind it if it is taken. Then it is taken too. */
    static String unique(String name, Set<String> taken) {
        String candidate = name;
        for (int i = 2; !taken.add(candidate); i++) {
            candidate = name + " (" + i + ")";
        }
        return candidate;
    }
}
