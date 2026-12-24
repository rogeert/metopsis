package com.metopsis.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Languages and titles that a film doesn't state, or states wrongly.
 *
 * @param languages by the index of the stream
 * @param titles by the index of the stream
 */
record TrackNames(Map<Integer, String> languages, Map<Integer, String> titles) {

    static final TrackNames NONE = new TrackNames(Map.of(), Map.of());

    TrackNames withLanguage(MediaStream track, String language) {
        return new TrackNames(with(languages, track, language), titles);
    }

    TrackNames withTitle(MediaStream track, String title) {
        return new TrackNames(languages, with(titles, track, title));
    }

    private static Map<Integer, String> with(Map<Integer, String> known, MediaStream track, String value) {
        Map<Integer, String> extended = new HashMap<>(known);
        extended.put(track.index(), value);
        return Map.copyOf(extended);
    }

    List<AudioStream> ofAudio(List<AudioStream> tracks) {
        return tracks.stream().map(track -> new AudioStream(
                track.index(), track.codecName(), track.sampleRate(), track.channels(), track.channelLayout(),
                track.bitRate(), track.dispositions(), tagsOf(track), track.properties())).toList();
    }

    List<SubtitleStream> ofSubtitles(List<SubtitleStream> tracks) {
        return tracks.stream().map(track -> new SubtitleStream(
                track.index(), track.codecName(), track.dispositions(), tagsOf(track), track.properties())).toList();
    }

    private Map<String, String> tagsOf(MediaStream track) {
        return Tags.with(track.tags(), languages.get(track.index()), titles.get(track.index()));
    }
}
