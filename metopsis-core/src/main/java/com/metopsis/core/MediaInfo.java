package com.metopsis.core;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * What ffprobe found out about a file.
 *
 * <p>Take it from {@link FFmpeg#probe(java.nio.file.Path)}. A minor version may add components, so the constructor and
 * record patterns can change; the accessors stay.
 *
 * @param input what was probed
 * @param formatName FFmpeg's names for the format, such as {@code matroska,webm}; see {@link #mayBe(Container)}
 * @param duration the length; empty if unknown
 * @param sizeBytes the size of the file; empty if unknown
 * @param bitRate the bits per second of all streams together; empty if unknown
 * @param streams all streams, in the order of the file
 * @param chapters the chapters, in the order of the file
 * @param tags the tags of the file, by the names in the file
 * @param properties everything else ffprobe says about the file, by ffprobe's names
 * @param rawJson ffprobe's complete answer
 */
public record MediaInfo(
        Input input,
        String formatName,
        Optional<Duration> duration,
        OptionalLong sizeBytes,
        OptionalLong bitRate,
        List<MediaStream> streams,
        List<Chapter> chapters,
        Map<String, String> tags,
        Map<String, String> properties,
        String rawJson) {

    private static final String NAME_SEPARATOR = ",";

    /** Copies the collections and checks that nothing is null. */
    public MediaInfo {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(formatName, "formatName");
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(sizeBytes, "sizeBytes");
        Objects.requireNonNull(bitRate, "bitRate");
        Objects.requireNonNull(rawJson, "rawJson");
        streams = List.copyOf(streams);
        chapters = List.copyOf(chapters);
        tags = Ordered.copyOf(tags);
        properties = Ordered.copyOf(properties);
    }

    /**
     * Whether the file may be in this format. FFmpeg can't tell some formats apart: an MP4 may also be a MOV, and a
     * WebM may also be a Matroska file.
     */
    public boolean mayBe(Container container) {
        return List.of(formatName.split(NAME_SEPARATOR)).contains(container.ffmpegName());
    }

    /** The video streams, including cover art. */
    public List<VideoStream> videoStreams() {
        return streamsOf(VideoStream.class);
    }

    /** The audio streams. */
    public List<AudioStream> audioStreams() {
        return streamsOf(AudioStream.class);
    }

    /** The subtitle streams. */
    public List<SubtitleStream> subtitleStreams() {
        return streamsOf(SubtitleStream.class);
    }

    private <S extends MediaStream> List<S> streamsOf(Class<S> type) {
        return streams.stream().filter(type::isInstance).map(type::cast).toList();
    }
}
