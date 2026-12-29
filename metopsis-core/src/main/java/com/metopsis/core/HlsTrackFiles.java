package com.metopsis.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What FFmpeg made of one picture size or audio track.
 *
 * @param codec as the master playlist names it, such as {@code avc1.640028}
 * @param segments in their order
 */
record HlsTrackFiles(String codec, List<Segment> segments) {

    private static final Pattern CODEC = Pattern.compile("CODECS=\"([^\"]+)\"");

    /** The length of a segment, and its name on the next line. */
    private static final Pattern SEGMENT = Pattern.compile("#EXTINF:([0-9.]+),[^\\n]*\\n([^#\\r\\n]+)");

    private static final int BITS = 8;

    /** One segment. */
    record Segment(double seconds, long bytes) {

        private double bitsPerSecond() {
            return bytes * BITS / seconds;
        }
    }

    /** Whether FFmpeg finished this track. It writes the playlist last. */
    static boolean areComplete(Path folder) {
        return Files.exists(folder.resolve(HlsLayout.PLAYLIST)) && Files.exists(folder.resolve(HlsLayout.CODEC_FILE));
    }

    /** Empty if the track has nothing in it, such as sound that is over before the part of the film starts. */
    static Optional<HlsTrackFiles> read(Path folder) throws IOException {
        Optional<String> codec = codecOf(folder);
        if (codec.isEmpty()) {
            return Optional.empty();
        }
        HlsTrackFiles files = new HlsTrackFiles(codec.get(), segmentsIn(folder));
        return files.seconds() > 0 ? Optional.of(files) : Optional.empty();
    }

    /** FFmpeg tells it for sound, and for the picture in transport streams. */
    private static Optional<String> codecOf(Path folder) throws IOException {
        Path start = folder.resolve(HlsLayout.START_FILE);
        Optional<String> picture = Files.exists(start) ? CodecBox.nameIn(start) : Optional.empty();
        if (picture.isPresent()) {
            return picture;
        }
        Matcher codec = CODEC.matcher(Files.readString(folder.resolve(HlsLayout.CODEC_FILE)));
        return codec.find() ? Optional.of(codec.group(1)) : Optional.empty();
    }

    /** Of a finished package, in which only the master playlist has the codecs. Empty if there is no such track. */
    static Optional<HlsTrackFiles> readFinished(Path folder) throws IOException {
        return Files.exists(folder.resolve(HlsLayout.PLAYLIST))
                ? Optional.of(new HlsTrackFiles("", segmentsIn(folder))) : Optional.empty();
    }

    private static List<Segment> segmentsIn(Path folder) throws IOException {
        List<Segment> segments = new ArrayList<>();
        Matcher segment = SEGMENT.matcher(Files.readString(folder.resolve(HlsLayout.PLAYLIST)));
        while (segment.find()) {
            segments.add(new Segment(
                    Double.parseDouble(segment.group(1)), Files.size(folder.resolve(segment.group(2)))));
        }
        return List.copyOf(segments);
    }

    /** The highest {@link #peakRate} of several tracks, whose segments are about as long as the longest. */
    static long highestPeak(List<HlsTrackFiles> tracks) {
        return tracks.stream().mapToLong(track -> track.peakRate(
                track.longestSegment())).max().orElse(0);
    }

    static long highestAverage(List<HlsTrackFiles> tracks) {
        return tracks.stream().mapToLong(HlsTrackFiles::averageRate).max().orElse(0);
    }

    double longestSegment() {
        return segments.stream().mapToDouble(Segment::seconds).max().orElse(0);
    }

    double seconds() {
        return segments.stream().mapToDouble(Segment::seconds).sum();
    }

    long averageRate() {
        double seconds = seconds();
        long bytes = segments.stream().mapToLong(Segment::bytes).sum();
        return seconds > 0 ? Math.round(bytes * BITS / seconds) : 0;
    }

    /**
     * The highest rate of a segment. HLS ignores those that are shorter than half the usual length: the last one can
     * be a single picture, whose rate would say nothing.
     */
    long peakRate(double usualSeconds) {
        return Math.round(segments.stream()
                .filter(segment -> segment.seconds() >= usualSeconds / 2)
                .mapToDouble(Segment::bitsPerSecond)
                .max()
                .orElse(averageRate()));
    }
}
