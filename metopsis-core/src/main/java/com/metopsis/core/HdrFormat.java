package com.metopsis.core;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Films that are brighter and more colourful than ordinary screens show. */
enum HdrFormat {
    HDR10("smpte2084", ""),
    /** What is lit most decides on all colours here. The fast way ignores that, and makes them too strong. */
    HLG("arib-std-b67", ":agamma=0");

    private static final Logger LOG = LoggerFactory.getLogger(HdrFormat.class);

    /** How bright white is in an HDR film, in candela per square meter (ITU-R BT.2408). */
    private static final int WHITE = 203;

    /** Most films are made for screens that get this bright. What is brighter becomes white. */
    private static final double BRIGHTEST = 1000;

    /** Below half of white nothing changes, and what is brighter gets closer together. */
    private static final double UNCHANGED = 0.5;

    private static final String USUAL_PRIMARIES = "bt2020";
    private static final String USUAL_MATRIX = "bt2020nc";
    private static final String UNKNOWN = "unknown";

    /** Those that zscale and ffprobe call the same. */
    private static final Set<String> PRIMARIES = Set.of(USUAL_PRIMARIES, "bt709", "smpte431", "smpte432");

    /** The others can't be converted: Dolby Vision without a picture for other screens has a matrix of its own. */
    private static final Set<String> MATRICES = Set.of(USUAL_MATRIX, "bt709");

    private static final Set<String> RANGES = Set.of("tv", "pc");

    /** Pictures can have an odd width or height, which only works if each pixel has a colour of its own. */
    private static final String FULL_COLOUR = "format=yuv444p10le,";

    private final String ffmpegName;
    private final String accuracy;

    HdrFormat(String ffmpegName, String accuracy) {
        this.ffmpegName = ffmpegName;
        this.accuracy = accuracy;
    }

    /** Empty if the film is for ordinary screens. */
    static Optional<HdrFormat> of(VideoStream film) {
        return Stream.of(values())
                .filter(format -> format.ffmpegName.equals(film.properties().get(ProbeKey.COLOR_TRANSFER.text())))
                .findFirst();
    }

    /**
     * The filters that make the colours of a film fit for ordinary screens and give 8 bits, with a comma before them;
     * empty if it needs none. They are slow, so the picture should have its final size before, which must be even.
     */
    static String toSdr(VideoStream film) {
        return sdrFilter(film).map(filter -> "," + filter).orElse("");
    }

    /** As {@link #toSdr}, without the comma. */
    static Optional<String> sdrFilter(VideoStream film) {
        return convertible(film).map(format -> format.filter(film) + ",zscale=t=bt709:m=bt709:r=tv:d=ordered,format="
                + PixelFormat.YUV420P.ffmpegName());
    }

    /** As {@link #toSdr}, but for single pictures of any size: gives red, green and blue. */
    static String toRgb(VideoStream film) {
        return convertible(film)
                .map(format -> "," + FULL_COLOUR + format.filter(film) + ",zscale=t=bt709:r=pc:d=ordered,format=gbrp")
                .orElse("");
    }

    /** Empty if the film needs no conversion, or there is none for it. */
    static Optional<HdrFormat> convertible(VideoStream film) {
        String matrix = property(film, ProbeKey.COLOR_SPACE);
        return of(film).filter(format -> matrix.equals(UNKNOWN) || MATRICES.contains(matrix));
    }

    /**
     * Gives light itself, without a curve. What the film says about its colours is only in the file with FFmpeg 9.1.
     */
    private String filter(VideoStream film) {
        String matrix = property(film, ProbeKey.COLOR_SPACE);
        String primaries = property(film, ProbeKey.COLOR_PRIMARIES);
        String range = property(film, ProbeKey.COLOR_RANGE);
        return "zscale=t=linear:p=bt709:npl=" + WHITE + accuracy
                + ":tin=" + ffmpegName
                + (primaries.equals(UNKNOWN) ? ":pin=" + USUAL_PRIMARIES : named(":pin=", primaries, PRIMARIES))
                + ":min=" + (matrix.equals(UNKNOWN) ? USUAL_MATRIX : matrix)
                + named(":rin=", range, RANGES)
                + ",format=gbrpf32le"
                + ",tonemap=mobius:param=" + UNCHANGED + ":desat=0:peak=" + BRIGHTEST / WHITE
                // They describe the brightness of the HDR film.
                + ",sidedata=delete:MASTERING_DISPLAY_METADATA,sidedata=delete:CONTENT_LIGHT_LEVEL";
    }

    private static String named(String option, String value, Set<String> known) {
        return known.contains(value) ? option + value : "";
    }

    private static String property(VideoStream film, ProbeKey key) {
        return film.properties().getOrDefault(key.text(), UNKNOWN);
    }

    /** Says that the colours will look wrong, if they should be converted but can't. */
    static void warnAbout(VideoStream film, Path target) {
        warn(film, "the film for " + target);
    }

    /** As {@link #warnAbout(VideoStream, Path)}, if nobody knows yet what is made. */
    static void warnAbout(VideoStream film) {
        warn(film, "an HDR film");
    }

    private static void warn(VideoStream film, String name) {
        of(film).filter(format -> convertible(film).isEmpty()).ifPresent(format -> LOG.warn(
                "The colours of {} will look wrong. It is in {} with \"{}\" colours, which Metopsis can't convert.",
                name, format, property(film, ProbeKey.COLOR_SPACE)));
    }
}
