package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;

/** What ffprobe could say about made-up films. */
final class Films {

    private Films() {}

    static final Path FILE = Path.of("film.mkv");

    static MediaInfo info(MediaStream... streams) {
        return of(Input.of(FILE), streams);
    }

    static MediaInfo of(Input input, MediaStream... streams) {
        return new MediaInfo(input, "matroska,webm", Optional.of(Duration.ofSeconds(20)), OptionalLong.empty(),
                OptionalLong.empty(), List.of(streams), List.of(), Map.of(), Map.of(), "{}");
    }

    static VideoStream video(int index, int width, int height) {
        return video(index, width, height, Rotation.NONE, Map.of());
    }

    static VideoStream video(
            int index, int width, int height, Rotation rotation, Map<String, String> properties) {
        return new VideoStream(index, Optional.of("h264"), width, height, rotation, OptionalDouble.of(25),
                Optional.empty(), OptionalLong.empty(), Set.of(), Map.of(), properties);
    }

    /** 1920x800, with 25 pictures a second. */
    static VideoStream film(String codec, String pixels, Rotation rotation, Map<String, String> properties) {
        return new VideoStream(0, Optional.of(codec), 1920, 800, rotation, OptionalDouble.of(25), Optional.of(pixels),
                OptionalLong.empty(), Set.of(), Map.of(), properties);
    }

    static VideoStream coverArt(int index) {
        return new VideoStream(index, Optional.of("mjpeg"), 600, 600, Rotation.NONE, OptionalDouble.empty(),
                Optional.empty(), OptionalLong.empty(), Set.of(Disposition.ATTACHED_PIC), Map.of(), Map.of());
    }

    static AudioStream audio(int index, int channels, Map<String, String> tags, Disposition... dispositions) {
        return new AudioStream(index, Optional.of("aac"), 48000, channels, Optional.empty(), OptionalLong.empty(),
                Set.of(dispositions), tags, Map.of());
    }

    static SubtitleStream subtitles(int index, String codec, Disposition... dispositions) {
        return new SubtitleStream(
                index, Optional.of(codec), Set.of(dispositions), Map.of("language", "eng"), Map.of());
    }
}
