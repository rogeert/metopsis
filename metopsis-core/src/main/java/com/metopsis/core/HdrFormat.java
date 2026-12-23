package com.metopsis.core;

import java.nio.file.Path;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Films with more colours than ordinary screens show. */
enum HdrFormat {
    HDR10("smpte2084"),
    HLG("arib-std-b67");

    private static final Logger LOG = LoggerFactory.getLogger(HdrFormat.class);
    private static final String TRANSFER = "color_transfer";

    private final String ffprobeName;

    HdrFormat(String ffprobeName) {
        this.ffprobeName = ffprobeName;
    }

    /** Says that the colours will look pale, if the film is in one of these. */
    static void warnAbout(VideoStream film, Path target) {
        Stream.of(values())
                .filter(format -> format.ffprobeName.equals(film.properties().get(TRANSFER)))
                .findFirst()
                .ifPresent(format -> LOG.warn(
                        "The film for {} is in {}. Its colours will look pale, because Metopsis can't convert them yet.",
                        target, format));
    }
}
