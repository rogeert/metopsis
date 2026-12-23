package com.metopsis.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * An audio or subtitle track of an HLS package, as players show it.
 *
 * @param stream where it comes from
 * @param number its position among the tracks of its type, counted from 1
 * @param name unique among the tracks of its type
 * @param isDefault whether players choose it unless the viewer picks another
 */
record HlsTrack<S extends MediaStream>(
        S stream, int number, String name, Optional<LanguageCode> language, boolean isDefault) {

    /**
     * Describes all tracks of one type.
     *
     * @param unnamed what to call a track without title and language, such as {@code Audio}
     * @param hasDefault whether one is the default: the first that the film marks, or else the first of all
     */
    static <S extends MediaStream> List<HlsTrack<S>> of(List<S> streams, String unnamed, boolean hasDefault) {
        Optional<S> chosen = Optional.empty();
        if (hasDefault) {
            chosen = streams.stream()
                    .filter(MediaStream::isDefault)
                    .findFirst()
                    .or(() -> streams.stream().findFirst());
        }
        Set<String> taken = new HashSet<>();
        List<HlsTrack<S>> tracks = new ArrayList<>();
        for (S stream : streams) {
            int number = tracks.size() + 1;
            Optional<LanguageCode> language = stream.language().flatMap(LanguageCode::of);
            String name = Tags.title(stream.tags()).map(HlsTrack::withoutQuotes)
                    .filter(title -> !title.isEmpty())
                    .or(() -> language.map(LanguageCode::englishName))
                    .orElse(unnamed + " " + number);
            tracks.add(new HlsTrack<>(
                    stream, number, unique(name, taken), language, chosen.filter(stream::equals).isPresent()));
        }
        return List.copyOf(tracks);
    }

    /** The same tracks, with the first as the default if there is none. */
    static <S extends MediaStream> List<HlsTrack<S>> withDefault(List<HlsTrack<S>> tracks) {
        if (tracks.isEmpty() || tracks.stream().anyMatch(HlsTrack::isDefault)) {
            return tracks;
        }
        HlsTrack<S> first = tracks.getFirst();
        List<HlsTrack<S>> changed = new ArrayList<>(tracks);
        changed.set(0, new HlsTrack<>(first.stream, first.number, first.name, first.language, true));
        return List.copyOf(changed);
    }

    /** A playlist can't have {@code "} or line breaks inside a name. */
    private static String withoutQuotes(String title) {
        return title.replace('"', '\'').replaceAll("\\p{Cntrl}+", " ").strip();
    }

    private static String unique(String name, Set<String> taken) {
        String candidate = name;
        for (int i = 2; !taken.add(candidate); i++) {
            candidate = name + " (" + i + ")";
        }
        return candidate;
    }
}
