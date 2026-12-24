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

    /** The others can't be converted: Dolby Vision without a picture for other screens has a matrix of its own. */
    private static final Set<String> MATRICES = Set.of(USUAL_MATRIX, "bt2020c", "bt709", UNKNOWN);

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
     * The filters that make the colours fit for ordinary screens and give 8 bits, with a comma before them; empty if the
     * film needs none. It is slow, so the picture should have its final size before.
     */
    static String toSdr(VideoStream film) {
        return of(film).filter(format -> isConvertible(film)).map(format -> "," + format.filter(film)).orElse("");
    }

    private static boolean isConvertible(VideoStream film) {
        return MATRICES.contains(property(film, ProbeKey.COLOR_SPACE));
    }

    private String filter(VideoStream film) {
        String missing = ":tin=" + ffmpegName
                + (isMissing(film, ProbeKey.COLOR_PRIMARIES) ? ":pin=" + USUAL_PRIMARIES : "")
                + (isMissing(film, ProbeKey.COLOR_SPACE) ? ":min=" + USUAL_MATRIX : "");
        return "zscale=t=linear:p=bt709:npl=" + WHITE + accuracy + missing
                + ",format=gbrpf32le"
                + ",tonemap=mobius:param=" + UNCHANGED + ":desat=0:peak=" + BRIGHTEST / WHITE
                + ",zscale=t=bt709:m=bt709:r=tv:d=ordered,format=" + PixelFormat.YUV420P.ffmpegName();
    }

    private static boolean isMissing(VideoStream film, ProbeKey key) {
        return property(film, key).equals(UNKNOWN);
    }

    private static String property(VideoStream film, ProbeKey key) {
        return film.properties().getOrDefault(key.text(), UNKNOWN);
    }

    /** Says that the colours will look wrong, if they should be converted but can't. */
    static void warnAbout(VideoStream film, Path target) {
        of(film).filter(format -> !isConvertible(film)).ifPresent(format -> LOG.warn(
                "The colours of the film for {} will look wrong. It is in {} with \"{}\" colours, which Metopsis can't"
                        + " convert.",
                target, format, property(film, ProbeKey.COLOR_SPACE)));
    }
}
